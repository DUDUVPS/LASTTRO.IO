(() => {
  localStorage.removeItem('lasttroToken');
  localStorage.removeItem('lasttroUser');
  const key = 'lasttroTheme';
  const root = document.documentElement;
  const saved = localStorage.getItem(key);
  root.dataset.theme = saved === 'light' ? 'light' : 'dark';

  function updateControls() {
    const light = root.dataset.theme === 'light';
    document.querySelectorAll('[data-theme-toggle]').forEach(button => {
      button.setAttribute('aria-label', light ? 'Ativar modo escuro' : 'Ativar modo claro');
      button.setAttribute('aria-pressed', String(light));
      button.title = light ? 'Modo escuro' : 'Modo claro';
      const icon = button.querySelector('i');
      if (icon) icon.className = light ? 'fa-solid fa-moon' : 'fa-solid fa-sun';
      const label = button.querySelector('[data-theme-label]');
      if (label) label.textContent = light ? 'Modo claro' : 'Modo escuro';
    });
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.content = light ? '#f5f7fb' : (location.pathname === '/app' ? '#0d0d0b' : '#0c0d15');
  }

  document.addEventListener('DOMContentLoaded', () => {
    const header = document.querySelector('.site-header .header-actions');
    if (header) {
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'theme-toggle';
      button.dataset.themeToggle = '';
      button.innerHTML = '<i class="fa-solid fa-sun" aria-hidden="true"></i>';
      header.prepend(button);
    }
    document.querySelectorAll('[data-theme-toggle]').forEach(button => {
      button.addEventListener('click', () => {
        root.dataset.theme = root.dataset.theme === 'light' ? 'dark' : 'light';
        localStorage.setItem(key, root.dataset.theme);
        updateControls();
      });
    });
    updateControls();
  });
})();
