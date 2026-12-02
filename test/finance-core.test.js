const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { parseMoneyCents, validDate, recalculateAccountBalances, invoiceMonthForPurchase, installmentCents, invoiceDueDate } = require('../finance-core');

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

test('faculdade preserva os dados ao mover um item entre colunas', async () => {
  const created = await request(tokenA, '/api/trabalhos', 'POST', {
    nome: 'Prova de calculo', tipo: 'Prova', disciplina: 'Calculo',
    inicio: '2026-12-08', status: 'ativo', anotacao: 'Revisar funcoes'
  });
  assert.equal(created.status, 201);
  const id = created.data.id;
  for (const status of ['andamento', 'concluido', 'ativo']) {
    const moved = await request(tokenA, `/api/trabalhos/${id}`, 'PUT', { status });
    assert.equal(moved.status, 200);
    assert.equal(moved.data.status, status);
    assert.equal(moved.data.disciplina, 'Calculo');
    assert.equal(moved.data.anotacao, 'Revisar funcoes');
  }
  assert.equal((await request(tokenB, '/api/trabalhos')).data.some(item => item.id === id), false);
  assert.equal((await request(tokenA, `/api/trabalhos/${id}`, 'DELETE')).status, 204);
});

test('fechamento, vencimento e parcelas preservam os centavos', () => {
  assert.equal(invoiceMonthForPurchase('2026-11-20', 20), '2026-11');
  assert.equal(invoiceMonthForPurchase('2026-11-21', 20), '2026-12');
  assert.equal(invoiceDueDate('2026-11', { fechamento: 20, vencimento: 5 }), '2026-12-05');
  assert.equal(invoiceDueDate('2027-02', { fechamento: 20, vencimento: 31 }), '2027-02-28');
  assert.deepEqual([0, 1, 2].map(index => installmentCents(10000, 3, index)), [3334, 3333, 3333]);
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

test('novo banco cria debito e credito no mesmo grupo de uma vez', async () => {
  const response = await request(tokenA, '/api/bancos', 'POST', {
    nome: 'Banco novo', identificacao: 'Conta principal', saldo: '12,33',
    creditoAtivo: true, limite: '1.200,00', usado: '234,00', vencimento: 10
  });
  assert.equal(response.status, 201);
  assert.equal(response.data.contas.length, 2);
  assert.equal(response.data.contas[0].saldo, 12.33);
  assert.equal(response.data.contas[1].limite, 1200);
  assert.equal(response.data.contas[0].groupId, response.data.contas[1].groupId);
  const invalid = await request(tokenA, '/api/bancos', 'POST', {
    nome: 'Invalido', saldo: '0,00', creditoAtivo: true, limite: '10,00', usado: '11,00'
  });
  assert.equal(invalid.status, 400);
  assert.equal((await request(tokenB, '/api/contas-cartoes')).data.some(item => item.nome === 'Banco novo'), false);
});

test('Lasttro Bank preserva centavos e mostra juros antes da retirada', async () => {
  assert.equal((await request(tokenA, '/api/banco/depositar', 'POST', { valor: '12,33' })).data.saldo, 12.33);
  const withdrawal = await request(tokenA, '/api/banco/retirar', 'POST', { valor: '12,33' });
  assert.equal(withdrawal.status, 201);
  assert.equal(withdrawal.data.valor, 12.33);
  assert.equal(withdrawal.data.juros, 0.49);
  assert.equal(withdrawal.data.totalDevolver, 12.82);
  assert.equal((await request(tokenA, '/api/dashboard')).data.banco.saldo, 0);
  assert.equal((await request(tokenA, '/api/banco/depositar', 'POST', { valor: '12,333' })).status, 400);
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

test('debito altera saldo; credito entra na fatura sem reduzir saldo', async () => {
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
  assert.equal(current.contasCartoes.find(item => item.id === card.data.id).usado, 0);
  assert.equal(current.faturas.find(item => item.cardId === card.data.id).openCents, 745);
  assert.equal((await request(tokenA, `/api/contas-cartoes/${account.id}`, 'DELETE')).status, 409);
  assert.equal((await request(tokenA, `/api/contas-cartoes/${card.data.id}`, 'DELETE')).status, 409);
});

test('faturas mensais aceitam pagamento parcial sem duplicar despesa', async () => {
  const account = (await request(tokenA, '/api/dashboard')).data.contasCartoes.find(item => item.nome === 'Origem');
  const card = await request(tokenA, '/api/contas-cartoes', 'POST', {
    tipo: 'cartao', nome: 'Cartao mensal', limite: '100,00', usado: '0,00', fechamento: 20, vencimento: 5
  });
  assert.equal(card.status, 201);
  const purchase = await request(tokenA, '/api/transacoes', 'POST', {
    tipo: 'saida', nome: 'Notebook', cat: 'Pessoal', val: '90,01', data: '2026-11-21',
    formaPagamento: 'credito', cartaoId: card.data.id, parcelas: 3
  });
  assert.equal(purchase.status, 201);
  assert.equal(purchase.data.invoiceStartMonth, '2026-12');
  let dashboard = (await request(tokenA, '/api/dashboard')).data;
  const invoices = dashboard.faturas.filter(item => item.cardId === card.data.id);
  assert.deepEqual(invoices.map(item => [item.month, item.totalCents, item.dueDate]), [
    ['2026-12', 3001, '2027-01-05'], ['2027-01', 3000, '2027-02-05'], ['2027-02', 3000, '2027-03-05']
  ]);
  assert.equal(dashboard.contasCartoes.find(item => item.id === card.data.id).usado, 0);
  const spendingBefore = dashboard.resumo.gastos;
  const balanceBefore = dashboard.contasCartoes.find(item => item.id === account.id).saldo;
  assert.equal((await request(tokenA, '/api/faturas/pagar', 'POST', {
    cardId: card.data.id, contaId: account.id, month: '2026-12', valor: '30,02'
  })).status, 400);
  const payment = await request(tokenA, '/api/faturas/pagar', 'POST', {
    cardId: card.data.id, contaId: account.id, month: '2026-12', valor: '10,01'
  });
  assert.equal(payment.status, 201, JSON.stringify(payment.data));
  dashboard = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(dashboard.faturas.find(item => item.cardId === card.data.id && item.month === '2026-12').openCents, 2000);
  assert.equal(dashboard.contasCartoes.find(item => item.id === account.id).saldo, Number((balanceBefore - 10.01).toFixed(2)));
  assert.equal(dashboard.resumo.gastos, spendingBefore);
  assert.equal((await request(tokenA, `/api/transacoes/${purchase.data.id}`, 'DELETE')).status, 409);
  assert.equal((await request(tokenA, `/api/transacoes/${purchase.data.id}`, 'PUT', { val: '1,00' })).status, 409);
  assert.equal((await request(tokenA, `/api/transacoes/${payment.data.id}`, 'DELETE')).status, 204);
  dashboard = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(dashboard.faturas.find(item => item.cardId === card.data.id && item.month === '2026-12').openCents, 3001);
  assert.equal(dashboard.contasCartoes.find(item => item.id === account.id).saldo, balanceBefore);
});

test('limite, edicao e isolamento da fatura sao validados no servidor', async () => {
  const ownerAccount = (await request(tokenA, '/api/dashboard')).data.contasCartoes.find(item => item.nome === 'Origem');
  const foreignAccount = await request(tokenB, '/api/contas-cartoes', 'POST', { tipo: 'conta', nome: 'Conta B', saldo: '500,00' });
  const card = await request(tokenA, '/api/contas-cartoes', 'POST', {
    tipo: 'cartao', nome: 'Limite pequeno', limite: '30,00', fechamento: 20, vencimento: 5
  });
  const purchase = await request(tokenA, '/api/transacoes', 'POST', {
    tipo: 'saida', nome: 'Teste do limite', cat: 'Outros', val: '29,99', data: '2026-11-18',
    formaPagamento: 'credito', cartaoId: card.data.id
  });
  assert.equal(purchase.status, 201);
  assert.equal((await request(tokenA, '/api/transacoes', 'POST', {
    tipo: 'saida', nome: 'Acima', val: '0,02', data: '2026-11-18', formaPagamento: 'credito', cartaoId: card.data.id
  })).status, 400);
  assert.equal((await request(tokenA, `/api/transacoes/${purchase.data.id}`, 'PUT', { val: '30,01' })).status, 400);
  let dashboard = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(dashboard.faturas.find(item => item.cardId === card.data.id).openCents, 2999);
  assert.equal((await request(tokenA, '/api/faturas/pagar', 'POST', {
    cardId: card.data.id, contaId: foreignAccount.data.id, month: '2026-11', valor: '1,00'
  })).status, 400);
  assert.equal((await request(tokenB, '/api/faturas/pagar', 'POST', {
    cardId: card.data.id, contaId: foreignAccount.data.id, month: '2026-11', valor: '1,00'
  })).status, 400);
  assert.equal((await request(tokenA, `/api/transacoes/${purchase.data.id}`, 'PUT', { val: '20,00' })).status, 200);
  dashboard = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(dashboard.faturas.find(item => item.cardId === card.data.id).openCents, 2000);
  assert.equal((await request(tokenA, '/api/faturas/pagar', 'POST', {
    cardId: card.data.id, contaId: ownerAccount.id, month: '2026-11', valor: '20,00'
  })).status, 201);
  dashboard = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(dashboard.faturas.find(item => item.cardId === card.data.id).openCents, 0);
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

test('editor de banco preserva saldo, centavos, historico e vinculo do cartao', async () => {
  const created = await request(tokenA, '/api/bancos', 'POST', {
    nome: 'Banco nativo', identificacao: 'Conta principal', saldo: '120,00',
    creditoAtivo: true, limite: '500,00', usado: '0,00', vencimento: 12, fechamento: 5
  });
  assert.equal(created.status, 201);
  const [account, card] = created.data.contas;
  const spent = await request(tokenA, '/api/transacoes', 'POST', {
    nome: 'Compra teste', tipo: 'saida', val: '12,33', data: '2026-11-28',
    formaPagamento: 'debito', contaId: account.id
  });
  assert.equal(spent.status, 201);
  assert.equal((await request(tokenB, `/api/bancos/${created.data.groupId}`, 'PUT', {
    nome: 'Invasao', saldo: '1,00', creditoAtivo: false
  })).status, 404);
  const edited = await request(tokenA, `/api/bancos/${created.data.groupId}`, 'PUT', {
    nome: 'Banco editado', identificacao: 'Reserva', saldo: '23,49',
    creditoAtivo: true, limite: '600,00', usado: '10,01', vencimento: 15, fechamento: 8
  });
  assert.equal(edited.status, 200, JSON.stringify(edited.data));
  let dashboard = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(dashboard.contasCartoes.find(item => item.id === account.id).saldo, 23.49);
  assert.equal(dashboard.contasCartoes.find(item => item.id === card.id).limite, 600);
  assert.ok(dashboard.transacoes.some(item => item.id === spent.data.id));
  assert.equal((await request(tokenA, `/api/bancos/${created.data.groupId}`, 'PUT', {
    nome: 'Banco editado', saldo: '23,49', creditoAtivo: false
  })).status, 409);
  const investment = await request(tokenA, '/api/investimentos', 'POST', { nome: 'Tesouro', valor: '12,33' });
  assert.equal(investment.status, 201);
  assert.equal((await request(tokenA, `/api/investimentos/${investment.data.id}`, 'PUT', { valor: '23,49' })).status, 200);
  dashboard = (await request(tokenA, '/api/dashboard')).data;
  assert.equal(dashboard.investimentosCarteira.find(item => item.id === investment.data.id).valor, 23.49);
});

test('banco guarda parcelamento anterior e impede comprometimento acima do limite', async () => {
  const tooMuch = await request(tokenA, '/api/bancos', 'POST', {
    nome: 'Cartao cheio', saldo: '0,00', creditoAtivo: true, limite: '100,00',
    usado: '50,00', parceladoTotal: '100,00', parcelas: 2, parcelasPagas: 0
  });
  assert.equal(tooMuch.status, 400);
  const bank = await request(tokenA, '/api/bancos', 'POST', {
    nome: 'Parcelas', saldo: '0,00', creditoAtivo: true, limite: '100,00',
    usado: '0,00', parceladoTotal: '90,01', parcelas: 3, parcelasPagas: 1
  });
  assert.equal(bank.status, 201, JSON.stringify(bank.data));
  const card = bank.data.contas.find(item => item.tipo === 'cartao');
  assert.equal(card.parceladoTotal, 90.01);
  assert.equal(card.parcelasPagas, 1);
  const invalid = await request(tokenA, `/api/bancos/${bank.data.groupId}`, 'PUT', {
    nome: 'Parcelas', saldo: '0,00', creditoAtivo: true, limite: '10,00',
    usado: '0,00', parceladoTotal: '90,01', parcelas: 3, parcelasPagas: 1
  });
  assert.equal(invalid.status, 400);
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
