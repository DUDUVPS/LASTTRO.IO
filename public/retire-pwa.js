window.addEventListener('load', async () => {
  if ('serviceWorker' in navigator) {
    try {
      const registrations = await navigator.serviceWorker.getRegistrations();
      for (const registration of registrations) {
        if (!registration.scope.startsWith(location.origin + '/')) continue;
        const subscription = await registration.pushManager?.getSubscription();
        const token = localStorage.getItem('lasttroToken');
        if (subscription && token) {
          await fetch('/api/push/unsubscribe', {
            method: 'POST',
            headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
            body: JSON.stringify({ endpoint: subscription.endpoint })
          }).catch(() => {});
        }
        await registration.unregister();
      }
    } catch (error) {
      console.warn('Nao foi possivel remover o PWA antigo:', error);
    }
  }
  if ('caches' in window) {
    const keys = await caches.keys().catch(() => []);
    await Promise.all(keys.filter(key => key.startsWith('lasttro-pwa-')).map(key => caches.delete(key)));
  }
});
