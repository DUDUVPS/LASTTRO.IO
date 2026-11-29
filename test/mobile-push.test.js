const test = require('node:test');
const assert = require('node:assert/strict');
const { sendToDevices } = require('../mobile-push');

test('FCM envia o aviso para o aparelho e remove apenas registro expirado', async () => {
  const calls = [];
  const messaging = {
    async send(message) {
      calls.push(message);
      if (message.fid === 'old-device') {
        const error = new Error('unregistered');
        error.code = 'messaging/registration-token-not-registered';
        throw error;
      }
      if (message.fid === 'retry-device') throw new Error('network');
      return 'projects/test/messages/1';
    }
  };
  const devices = ['good-device', 'old-device', 'retry-device'].map(fid => ({ fid }));
  const result = await sendToDevices(devices, { id: 'bill-1', title: 'Boleto', body: 'Vence hoje' }, messaging);
  assert.equal(result.sent, 1);
  assert.equal(result.failed, 2);
  assert.equal(result.removed, 1);
  assert.deepEqual(result.devices.map(device => device.fid), ['good-device', 'retry-device']);
  assert.equal(calls[0].fid, 'good-device');
  assert.equal(calls[0].android.priority, 'high');
  assert.equal(calls[0].android.notification.channelId, 'lasttro_reminders');
});

test('sem configuracao Firebase nao tenta enviar e preserva os aparelhos', async () => {
  const devices = [{ fid: 'good-device' }];
  const result = await sendToDevices(devices, { title: 'Aviso', body: 'Teste' }, null);
  assert.equal(result.sent, 0);
  assert.deepEqual(result.devices, devices);
});
