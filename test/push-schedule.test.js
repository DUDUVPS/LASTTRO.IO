const test = require('node:test');
const assert = require('node:assert/strict');
const { selectScheduledAlert, trimPushHistory } = require('../push-schedule');

const alerts = [
  { id: 'task-1', title: 'Prazo da faculdade' },
  { id: 'finance-save-2026-11', title: 'Que tal investir?' }
];

test('push agendado usa horario de Sao Paulo e evita repetir o mesmo aviso no dia', () => {
  const now = new Date('2026-11-29T15:00:00Z');
  const first = selectScheduledAlert({}, alerts, now);
  assert.equal(first.key, '2026-11-29:task-1');
  const user = { pushAlertHistory: { [first.key]: now.getTime() } };
  assert.equal(selectScheduledAlert(user, alerts, now).alert.id, 'finance-save-2026-11');
  assert.equal(selectScheduledAlert(user, alerts, new Date('2026-11-29T09:00:00Z')), null);
});

test('push agendado respeita intervalo e ignora aviso generico', () => {
  const now = new Date('2026-11-29T15:00:00Z');
  assert.equal(selectScheduledAlert({ lastPushSentAt: now.getTime() - 60_000 }, alerts, now), null);
  assert.equal(selectScheduledAlert({}, [{ id: 'general-2026-11' }], now), null);
  assert.equal(trimPushHistory({ '2026-11-01:old': 1, '2026-11-29:new': 2 }, now)['2026-11-01:old'], undefined);
});
