const { initializeApp, cert } = require('firebase-admin/app');
const { getMessaging } = require('firebase-admin/messaging');

function createMessaging(serviceAccountJson = process.env.FIREBASE_SERVICE_ACCOUNT_JSON) {
  if (!serviceAccountJson) return null;
  try {
    const serviceAccount = JSON.parse(serviceAccountJson);
    const app = initializeApp({ credential: cert(serviceAccount) }, 'lasttro-mobile-push');
    return getMessaging(app);
  } catch (error) {
    console.error('Firebase Cloud Messaging nao configurado. Confira FIREBASE_SERVICE_ACCOUNT_JSON.');
    return null;
  }
}

async function sendToDevices(devices, alert, messaging) {
  if (!messaging) return { sent: 0, failed: 0, removed: 0, devices };
  const keep = [];
  let sent = 0;
  let failed = 0;
  for (const device of devices) {
    try {
      await messaging.send({
        fid: device.fid,
        notification: { title: alert.title, body: alert.body },
        data: { alertId: alert.id || '', section: alert.section || 'notifications' },
        android: {
          priority: 'high',
          notification: { channelId: 'lasttro_reminders', tag: alert.id || 'lasttro-alert' }
        }
      });
      keep.push(device);
      sent++;
    } catch (error) {
      failed++;
      console.warn('Falha ao enviar FCM:', error.code || 'erro de rede');
      if (!['messaging/registration-token-not-registered', 'messaging/invalid-registration-token'].includes(error.code)) {
        keep.push(device);
      }
    }
  }
  return { sent, failed, removed: devices.length - keep.length, devices: keep };
}

module.exports = { createMessaging, sendToDevices };
