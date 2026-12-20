// Levý panel: šířka (tažení), sbalení do ikon, klávesová zkratka
const Sidebar = (() => {
  const KEY = 'dropr.sidebar';
  const MIN = 210, MAX = 400, DEFAULT = 270;
  const app = document.getElementById('app');
  const toggleBtn = document.getElementById('sidebar-toggle');
  const resizer = document.getElementById('resizer');

  const saved = Store.getObject(KEY);
  let width = Math.min(MAX, Math.max(MIN, Number(saved.width) || DEFAULT));
  let collapsed = Boolean(saved.collapsed);

  const save = () => Store.set(KEY, { width, collapsed });

  function apply() {
    app.style.setProperty('--sidebar-w', width + 'px');
    app.classList.toggle('collapsed', collapsed);
    toggleBtn.setAttribute('aria-expanded', String(!collapsed));
    const label = collapsed ? 'Rozbalit panel' : 'Sbalit panel';
    toggleBtn.title = label + ' (Ctrl+B)';
    toggleBtn.setAttribute('aria-label', label);
    document.dispatchEvent(new CustomEvent('sidebar:change', { detail: { collapsed, width } }));
  }

  function setCollapsed(value) {
    collapsed = Boolean(value);
    apply();
    save();
  }
  const toggle = () => setCollapsed(!collapsed);

  function resetWidth() {
    width = DEFAULT;
    apply();
    save();
  }

  // Tažení za pravý okraj panelu
  resizer.addEventListener('pointerdown', (e) => {
    if (e.button !== 0) return;
    e.preventDefault();
    app.classList.add('resizing');
    const move = (ev) => {
      const max = Math.min(MAX, window.innerWidth * 0.45);
      width = Math.round(Math.min(max, Math.max(MIN, ev.clientX)));
      apply();
    };
    const up = () => {
      app.classList.remove('resizing');
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', up);
      save();
    };
    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', up);
  });
  resizer.addEventListener('dblclick', resetWidth);

  toggleBtn.addEventListener('click', toggle);
  document.addEventListener('keydown', (e) => {
    if (e.ctrlKey && !e.altKey && !e.shiftKey && e.key.toLowerCase() === 'b') {
      e.preventDefault();
      toggle();
    }
  });

  apply();
  return { toggle, setCollapsed, resetWidth, isCollapsed: () => collapsed };
})();
