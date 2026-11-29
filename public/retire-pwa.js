window.addEventListener('load', async () => {
  if ('serviceWorker' in navigator) {
    try {
      const registrations = await navigator.serviceWorker.getRegistrations();
      for (const registration of registrations) {
        if (!registration.scope.startsWith(location.origin + '/')) continue;
        await registration.unregister();
      }
    } catch (error) {
      console.warn('Nao foi possivel remover o PWA antigo:', error);
    }
  }
  if ('caches' in window) {
    const keys = await caches.keys().catch(() => []);
    await Promise.all(keys.filter(key => key.startsWith('lasttro-pwa-')).map(key => caches.delete(key))).catch(() => {});
  }
});
