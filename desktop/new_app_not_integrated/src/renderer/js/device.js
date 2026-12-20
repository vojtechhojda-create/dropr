// Zařízení v panelu a jeho stránka (ukázková data, bez síťových funkcí)
(() => {
  const $ = (id) => document.getElementById(id);
  const KEY = 'dropr.device';
  const DEFAULTS = { name: 'Pixel 8', trust: 'ask', notify: true, send: true, removed: false };
  const state = { ...DEFAULTS, ...Store.getObject(KEY) };
  const save = () => Store.set(KEY, state);

  const btn = $('device-btn');
  const title = $('device-title');
  const removeBtn = $('device-remove');
  const sectionTitle = document.querySelector('.sidebar .section-title');

  function renderButton() {
    btn.querySelector('b').textContent = state.name;
    btn.title = `${state.name} · Připojeno`;
  }

  function renderRemoved() {
    btn.classList.toggle('hidden', state.removed);
    $('devices-empty').classList.toggle('hidden', !state.removed);
    if (state.removed && Views.current() === 'device') Views.show(null);
  }

  function syncControls() {
    title.value = state.name;
    document.querySelectorAll('input[name="trust"]').forEach((r) => { r.checked = r.value === state.trust; });
    document.querySelectorAll('input[data-device]').forEach((el) => { el.checked = Boolean(state[el.dataset.device]); });
  }

  // ---------- Přejmenování ----------
  title.addEventListener('input', () => {
    const name = title.value.trim();
    if (!name) return;
    state.name = name;
    save();
    renderButton();
  });
  title.addEventListener('blur', () => { if (!title.value.trim()) title.value = state.name; });
  title.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') title.blur();
    if (e.key === 'Escape') { title.value = state.name; title.blur(); }
  });

  // ---------- Volby ----------
  document.querySelectorAll('input[name="trust"]').forEach((r) =>
    r.addEventListener('change', () => { state.trust = r.value; save(); }));
  document.querySelectorAll('input[data-device]').forEach((el) =>
    el.addEventListener('change', () => { state[el.dataset.device] = el.checked; save(); }));

  // ---------- Odebrání (dvoukrokové) ----------
  let timer = null;
  removeBtn.addEventListener('click', () => {
    if (!removeBtn.classList.contains('confirm')) {
      removeBtn.classList.add('confirm');
      removeBtn.textContent = 'Opravdu?';
      timer = setTimeout(() => {
        removeBtn.classList.remove('confirm');
        removeBtn.textContent = 'Odebrat';
      }, 3000);
      return;
    }
    clearTimeout(timer);
    state.removed = true;
    save();
    removeBtn.classList.remove('confirm');
    removeBtn.textContent = 'Odebrat';
    renderRemoved();
  });

  // ---------- Start ----------
  renderButton();
  renderRemoved();
  syncControls();
})();
