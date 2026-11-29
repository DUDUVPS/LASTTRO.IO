const TIME_ZONE = 'America/Sao_Paulo';
const MIN_INTERVAL_MS = 2 * 60 * 60 * 1000;

function localDateAndHour(now) {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone: TIME_ZONE,
    year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', hourCycle: 'h23'
  }).formatToParts(now);
  const part = type => parts.find(item => item.type === type).value;
  return { date: `${part('year')}-${part('month')}-${part('day')}`, hour: Number(part('hour')) };
}

function selectScheduledAlert(user, alerts, now = new Date()) {
  const { date, hour } = localDateAndHour(now);
  if (hour < 8 || hour >= 22 || now.getTime() - Number(user.lastPushSentAt || 0) < MIN_INTERVAL_MS) return null;
  const history = user.pushAlertHistory || {};
  const alert = alerts.find(item => item.id && !item.id.startsWith('general-') && !history[`${date}:${item.id}`]);
  return alert ? { alert, key: `${date}:${alert.id}` } : null;
}

function trimPushHistory(history, now = new Date()) {
  const cutoff = localDateAndHour(new Date(now.getTime() - 8 * 86400000)).date;
  return Object.fromEntries(Object.entries(history || {}).filter(([key]) => key.slice(0, 10) >= cutoff).slice(-100));
}

module.exports = { selectScheduledAlert, trimPushHistory };
