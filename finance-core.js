const MAX_CENTS = 1_000_000_000_000;

function parseMoneyCents(value) {
  const raw = String(value ?? '').trim().replace(/^R\$\s*/, '').replace(/\s/g, '');
  if (!raw) return null;
  const sign = raw.startsWith('-') ? -1 : 1;
  const unsigned = raw.replace(/^[+-]/, '');
  let normalized;
  if (/^\d{1,3}(?:\.\d{3})+(?:,\d{1,2})?$/.test(unsigned)) {
    normalized = unsigned.replace(/\./g, '').replace(',', '.');
  } else if (/^\d+(?:[.,]\d{1,2})?$/.test(unsigned)) {
    normalized = unsigned.replace(',', '.');
  } else {
    return null;
  }
  const [whole, fraction = ''] = normalized.split('.');
  const cents = Number(whole) * 100 + Number(fraction.padEnd(2, '0'));
  return Number.isSafeInteger(cents) && cents <= MAX_CENTS ? cents * sign : null;
}

function centsToMoney(cents) {
  return cents / 100;
}

function transactionCents(transaction) {
  if (Number.isSafeInteger(transaction?.amountCents) && transaction.amountCents >= 0) {
    return transaction.amountCents;
  }
  return Math.abs(parseMoneyCents(transaction?.val) ?? 0);
}

function accountDeltaCents(transactions, accountId) {
  return (transactions || []).reduce((total, transaction) => {
    if (transaction.deletedAt) return total;
    const amount = transactionCents(transaction);
    if (transaction.tipo === 'transferencia') {
      if (transaction.contaId === accountId) total -= amount;
      if (transaction.toAccountId === accountId) total += amount;
    } else if (transaction.formaPagamento === 'debito' && transaction.contaId === accountId) {
      if (transaction.tipo === 'entrada') total += amount;
      if (transaction.tipo === 'saida') total -= amount;
    }
    return total;
  }, 0);
}

function recalculateAccountBalances(accounts, transactions) {
  return accounts.map(account => {
    if (account.tipo !== 'conta') return account;
    const delta = accountDeltaCents(transactions, account.id);
    const initialBalanceCents = Number.isSafeInteger(account.initialBalanceCents)
      ? account.initialBalanceCents
      : (parseMoneyCents(account.saldo) ?? 0) - delta;
    return { ...account, initialBalanceCents, saldo: centsToMoney(initialBalanceCents + delta) };
  });
}

function accountById(data, id) {
  return (data.contasCartoes || []).find(item => item.id === id && item.tipo === 'conta');
}

function validDate(value) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const [year, month, day] = value.split('-').map(Number);
  return new Date(Date.UTC(year, month - 1, day)).toISOString().slice(0, 10) === value;
}

function validateTransfer(data, transaction) {
  if (!Number.isSafeInteger(transaction.amountCents) || transaction.amountCents <= 0) return 'Informe um valor maior que zero.';
  if (!validDate(transaction.data)) return 'Informe uma data valida.';
  if (!transaction.contaId || !transaction.toAccountId || transaction.contaId === transaction.toAccountId) return 'Escolha duas contas diferentes.';
  const source = accountById(data, transaction.contaId);
  const target = accountById(data, transaction.toAccountId);
  if (!source || !target) return 'Uma das contas nao pertence a este usuario.';
  if ((parseMoneyCents(source.saldo) ?? 0) < transaction.amountCents) return 'Saldo insuficiente na conta de origem.';
  return '';
}

function validateTransactionAccounts(data, transaction) {
  if (!validDate(transaction.data)) return 'Informe uma data valida.';
  if (transaction.tipo === 'transferencia') return validateTransfer(data, transaction);
  if (transaction.formaPagamento === 'credito' && transaction.cartaoId) {
    const card = (data.contasCartoes || []).find(item => item.id === transaction.cartaoId && item.tipo === 'cartao');
    if (!card) return 'Cartao nao encontrado nesta conta.';
  }
  if (transaction.contaId && !accountById(data, transaction.contaId)) return 'Conta nao encontrada para este usuario.';
  return '';
}

function applyTransactionAccountEffect(data, transaction, direction = 1) {
  if (!transaction) return;
  const amount = transactionCents(transaction) * direction;
  if (!amount) return;
  if (transaction.tipo === 'transferencia') {
    const source = accountById(data, transaction.contaId);
    const target = accountById(data, transaction.toAccountId);
    if (source) source.saldo = centsToMoney((parseMoneyCents(source.saldo) ?? 0) - amount);
    if (target) target.saldo = centsToMoney((parseMoneyCents(target.saldo) ?? 0) + amount);
    return;
  }
  if (transaction.formaPagamento === 'credito' && transaction.tipo === 'saida') {
    if (Number(transaction.parcelas || 1) > 1) return;
    const card = (data.contasCartoes || []).find(item => item.id === transaction.cartaoId && item.tipo === 'cartao');
    if (card) card.usado = centsToMoney(Math.max(0, (parseMoneyCents(card.usado) ?? 0) + amount));
    return;
  }
  if (transaction.formaPagamento === 'debito') {
    const account = accountById(data, transaction.contaId);
    if (account) {
      const signed = transaction.tipo === 'entrada' ? amount : -amount;
      account.saldo = centsToMoney((parseMoneyCents(account.saldo) ?? 0) + signed);
    }
  }
}

module.exports = {
  parseMoneyCents,
  centsToMoney,
  transactionCents,
  accountDeltaCents,
  recalculateAccountBalances,
  validDate,
  validateTransfer,
  validateTransactionAccounts,
  applyTransactionAccountEffect
};
