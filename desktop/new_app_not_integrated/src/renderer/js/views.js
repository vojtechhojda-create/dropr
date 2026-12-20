// Správa obrazovek v hlavním poli – vždy je otevřená nejvýš jedna
const Views = (() => {
  let current = null;
  let currentKey = null;

  // Tlačítko je aktivní, pokud ukazuje na otevřenou obrazovku (a u seznamů i na správnou položku)
  const matches = (b, name, key) =>
    b.dataset.view === name && (b.dataset.key === undefined || b.dataset.key === key);

  function show(name, key = null) {
    current = name;
    currentKey = key;
    document.querySelectorAll('.view').forEach((v) => v.classList.toggle('hidden', v.id !== 'view-' + name));
    document.querySelectorAll('.sidebar .nav-btn[data-view]').forEach((b) => {
      const on = name !== null && matches(b, name, key);
      b.classList.toggle('active', on);
      if (on) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current');
    });
    document.dispatchEvent(new CustomEvent('view:change', { detail: { name, key } }));
  }
  const toggle = (name, key = null) => (current === name && currentKey === key ? show(null) : show(name, key));

  // Delegování kliknutí – fungují i tlačítka přidaná později (např. zařízení poblíž)
  document.querySelector('.sidebar').addEventListener('click', (e) => {
    const b = e.target.closest('.nav-btn[data-view]');
    if (b) toggle(b.dataset.view, b.dataset.key ?? null);
  });

  document.addEventListener('keydown', (e) => {
    if (e.ctrlKey && !e.altKey && !e.shiftKey && e.key === ',') { e.preventDefault(); toggle('settings'); }
    // Esc zavře obrazovku (v textovém poli jen opustí pole)
    if (e.key === 'Escape' && current && e.target.tagName !== 'INPUT') show(null);
  });

  return { show, toggle, current: () => current, currentKey: () => currentKey };
})();
