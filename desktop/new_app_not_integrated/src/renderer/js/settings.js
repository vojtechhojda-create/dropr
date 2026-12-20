// Obrazovka Nastavení
(() => {
  const $ = (id) => document.getElementById(id);
  const api = window.dropr; // most z preload.js (nemusí existovat při ladění v prohlížeči)

  // ---------- Hodnoty ----------
  const KEY = 'dropr.settings';
  const DEFAULTS = {
    motion: true,
    accent: 'green',
    zoom: '1',
    radius: 'normal',
    alwaysOnTop: false,
    notify: true,
    sound: false,
    onExists: 'ask',
    downloadDir: null,
  };
  const settings = { ...DEFAULTS, ...Store.getObject(KEY) };
  const save = () => Store.set(KEY, settings);

  // Co se stane po změně dané volby
  const effects = {
    motion: () => document.documentElement.classList.toggle('no-motion', !settings.motion),
    accent: () => Theme.applyAccent(settings.accent),
    radius: () => Theme.applyRadius(settings.radius),
    zoom: () => api && api.setZoom(settings.zoom),
    alwaysOnTop: () => api && api.setAlwaysOnTop(settings.alwaysOnTop),
  };

  function change(key, value) {
    settings[key] = value;
    save();
    if (effects[key]) effects[key]();
    syncControls();
  }

  // ---------- Ovládací prvky ----------
  // Přepínače [data-setting] (checkbox)
  document.querySelectorAll('input.switch[data-setting]').forEach((el) =>
    el.addEventListener('change', () => change(el.dataset.setting, el.checked)));

  // Výběr z možností .segmented[data-setting]
  document.querySelectorAll('.segmented[data-setting]').forEach((group) =>
    group.addEventListener('click', (e) => {
      const b = e.target.closest('button[data-value]');
      if (b) change(group.dataset.setting, b.dataset.value);
    }));

  // Barvy zvýraznění
  const swatches = $('set-accent');
  Object.entries(Theme.ACCENTS).forEach(([key, a]) => {
    const b = document.createElement('button');
    b.type = 'button';
    b.className = 'swatch';
    b.setAttribute('role', 'radio');
    b.dataset.value = key;
    b.title = a.label;
    b.setAttribute('aria-label', a.label);
    b.style.background = a.color;
    swatches.appendChild(b);
  });
  swatches.addEventListener('click', (e) => {
    const b = e.target.closest('.swatch');
    if (b) change('accent', b.dataset.value);
  });

  function syncControls() {
    document.querySelectorAll('input.switch[data-setting]').forEach((el) => { el.checked = Boolean(settings[el.dataset.setting]); });
    document.querySelectorAll('.segmented[data-setting], .swatches').forEach((group) => {
      const key = group.dataset.setting || 'accent';
      group.querySelectorAll('[data-value]').forEach((b) =>
        b.setAttribute('aria-checked', String(b.dataset.value === String(settings[key]))));
    });
  }

  // ---------- Postranní panel ----------
  const swCollapsed = $('set-collapsed');
  swCollapsed.checked = Sidebar.isCollapsed();
  swCollapsed.addEventListener('change', () => Sidebar.setCollapsed(swCollapsed.checked));
  document.addEventListener('sidebar:change', (e) => { swCollapsed.checked = e.detail.collapsed; });
  $('set-reset-width').addEventListener('click', Sidebar.resetWidth);

  // ---------- Složka pro přijaté soubory ----------
  const dirEl = $('set-dir');
  let defaultDir = '';
  const currentDir = () => settings.downloadDir || defaultDir;
  function showDir() {
    dirEl.textContent = currentDir() || '–';
    dirEl.title = currentDir();
  }
  $('set-dir-change').addEventListener('click', async () => {
    if (!api) return;
    const picked = await api.pickFolder(currentDir());
    if (picked) { change('downloadDir', picked); showDir(); }
  });
  $('set-dir-open').addEventListener('click', () => { if (api && currentDir()) api.openFolder(currentDir()); });

  // ---------- Obnovení výchozího nastavení (dvoukrokové) ----------
  const resetBtn = $('set-reset-all');
  let resetTimer = null;
  resetBtn.addEventListener('click', () => {
    if (!resetBtn.classList.contains('confirm')) {
      resetBtn.classList.add('confirm');
      resetBtn.textContent = 'Opravdu?';
      resetTimer = setTimeout(() => {
        resetBtn.classList.remove('confirm');
        resetBtn.textContent = 'Obnovit';
      }, 3000);
      return;
    }
    clearTimeout(resetTimer);
    Store.remove(KEY);
    Store.remove('dropr.sidebar');
    Store.remove('dropr.device');
    if (api) { api.setZoom(1); api.setAlwaysOnTop(false); }
    location.reload();
  });

  // ---------- O aplikaci ----------
  if (api) {
    $('about-electron').textContent = api.electronVersion || '–';
    api.getVersion().then((v) => { $('about-version').textContent = v; }).catch(() => {});
    api.getDefaultDownloadDir().then((d) => { defaultDir = d; showDir(); }).catch(() => {});
  }

  // ---------- Start ----------
  Object.keys(effects).forEach((key) => {
    // výchozí hodnoty, které nic nemění, se nemusí znovu použít
    if (settings[key] !== DEFAULTS[key]) effects[key]();
  });
  syncControls();
  showDir();
})();
