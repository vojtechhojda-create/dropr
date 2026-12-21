// Správa obrazovek v hlavním poli – vždy je otevřená nejvýš jedna
const Views = (() => {
  let current = 'home';
  let currentKey = null;

  const matches = (b, name, key) =>
    b.dataset.view === name && (b.dataset.key === undefined || b.dataset.key === key);

  function show(name, key = null) {
    const target = name || 'home';
    current = target;
    currentKey = target === 'home' ? null : key;
    document.querySelectorAll('.view').forEach((v) => v.classList.toggle('hidden', v.id !== 'view-' + target));
    document.querySelectorAll('.sidebar .nav-btn[data-view]').forEach((b) => {
      const on = matches(b, target, currentKey);
      b.classList.toggle('active', on);
      if (on) b.setAttribute('aria-current', 'page');
      else b.removeAttribute('aria-current');
    });
    document.dispatchEvent(new CustomEvent('view:change', { detail: { name: target, key: currentKey } }));
  }

  const toggle = (name, key = null) =>
    current === name && currentKey === key && name !== 'home' ? show('home') : show(name, key);

  document.querySelector('.sidebar').addEventListener('click', (e) => {
    const b = e.target.closest('.nav-btn[data-view]');
    if (b) toggle(b.dataset.view, b.dataset.key ?? null);
  });

  document.addEventListener('keydown', (e) => {
    if (e.ctrlKey && !e.altKey && !e.shiftKey && e.key === ',') {
      e.preventDefault();
      toggle('settings');
    }
    if (e.key === 'Escape' && current !== 'home' && e.target.tagName !== 'INPUT' && e.target.tagName !== 'TEXTAREA') {
      if (typeof UI !== 'undefined' && UI.isModalOpen()) return;
      show('home');
    }
  });

  return { show, toggle, current: () => current, currentKey: () => currentKey };
})();
