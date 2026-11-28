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
    } else if (transaction.tipo === 'pagamento_fatura' && transaction.contaId === accountId) {
      total -= amount;
    } else if (transaction.formaPagamento === 'debito' && transaction.contaId === accountId) {
      if (transaction.tipo === 'entrada') total += amount;
      if (transaction.tipo === 'saida') total -= amount;
    }
    return total;
  }, 0);
}

function shiftInvoiceMonth(month, offset) {
  const [year, number] = month.split('-').map(Number);
  const date = new Date(Date.UTC(year, number - 1 + offset, 1));
  return date.toISOString().slice(0, 7);
}

function invoiceMonthForPurchase(date, closingDay) {
  if (!validDate(date)) return null;
  return shiftInvoiceMonth(date.slice(0, 7), Number(date.slice(8)) > closingDay ? 1 : 0);
}

function invoiceDueDate(month, card) {
  const closing = Math.min(28, Math.max(1, Number(card.fechamento) || 1));
  const due = Math.min(31, Math.max(1, Number(card.vencimento) || 1));
  const dueMonth = shiftInvoiceMonth(month, due <= closing ? 1 : 0);
  const [year, number] = dueMonth.split('-').map(Number);
  const lastDay = new Date(Date.UTC(year, number, 0)).getUTCDate();
  return `${dueMonth}-${String(Math.min(due, lastDay)).padStart(2, '0')}`;
}

function installmentCents(total, count, index) {
  const base = Math.floor(total / count);
  return base + (index < total % count ? 1 : 0);
}

function cardInvoices(data, cardId) {
  const card = (data.contasCartoes || []).find(item => item.id === cardId && item.tipo === 'cartao');
  if (!card) return [];
  const invoices = new Map();
  const ensure = month => {
    if (!invoices.has(month)) invoices.set(month, { cardId, month, dueDate: invoiceDueDate(month, card), totalCents: 0, paidCents: 0, items: [] });
    return invoices.get(month);
  };
  for (const transaction of data.transacoes || []) {
    if (transaction.cartaoId !== cardId || transaction.deletedAt) continue;
    if (transaction.tipo === 'saida' && transaction.formaPagamento === 'credito' && transaction.invoiceStartMonth) {
      const count = Math.max(1, Math.min(120, Number(transaction.parcelas) || 1));
      for (let index = 0; index < count; index++) {
        const month = shiftInvoiceMonth(transaction.invoiceStartMonth, index);
        const amountCents = installmentCents(transactionCents(transaction), count, index);
        const invoice = ensure(month);
        invoice.totalCents += amountCents;
        invoice.items.push({ transactionId: transaction.id, name: transaction.nome, installment: index + 1, count, amountCents });
      }
    } else if (transaction.tipo === 'pagamento_fatura' && transaction.invoiceMonth) {
      ensure(transaction.invoiceMonth).paidCents += transactionCents(transaction);
    }
  }
  return [...invoices.values()].map(invoice => ({ ...invoice, openCents: invoice.totalCents - invoice.paidCents }))
    .sort((a, b) => a.month.localeCompare(b.month));
}

function cardCommitmentCents(data, card) {
  const manual = parseMoneyCents(card.parceladoTotal) ?? 0;
  const count = Math.max(1, Number(card.parcelas) || 1);
  const paid = Math.min(count, Math.max(0, Number(card.parcelasPagas) || 0));
  const manualRemaining = Array.from({ length: count - paid }, (_, index) => installmentCents(manual, count, paid + index))
    .reduce((sum, cents) => sum + cents, 0);
  const legacyInstallments = (data.transacoes || [])
    .filter(item => item.cartaoId === card.id && item.tipo === 'saida' && item.formaPagamento === 'credito' && !item.invoiceStartMonth && Number(item.parcelas || 1) > 1)
    .reduce((sum, item) => {
      const count = Math.max(1, Number(item.parcelas) || 1);
      const paid = Math.min(count, Math.max(0, Number(item.parcelasPagas) || 0));
      let remaining = 0;
      for (let index = paid; index < count; index++) remaining += installmentCents(transactionCents(item), count, index);
      return sum + remaining;
    }, 0);
  return (parseMoneyCents(card.usado) ?? 0) + manualRemaining + legacyInstallments
    + cardInvoices(data, card.id).reduce((sum, invoice) => sum + invoice.openCents, 0);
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
  if (transaction.tipo === 'pagamento_fatura') {
    const account = accountById(data, transaction.contaId);
    if (account) account.saldo = centsToMoney((parseMoneyCents(account.saldo) ?? 0) - amount);
    return;
  }
  if (transaction.formaPagamento === 'credito' && transaction.tipo === 'saida') {
    if (transaction.invoiceStartMonth) return;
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
  applyTransactionAccountEffect,
  shiftInvoiceMonth,
  invoiceMonthForPurchase,
  invoiceDueDate,
  installmentCents,
  cardInvoices,
  cardCommitmentCents
};
