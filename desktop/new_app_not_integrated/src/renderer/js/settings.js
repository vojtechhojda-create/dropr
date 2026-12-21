'use strict';

// Obrazovka Nastavení (vzhled, okno, přenosy i identita počítače)
(() => {
  const $ = (id) => document.getElementById(id);
  const api = window.dropr;

  const KEY = 'dropr.settings';
  const DEFAULTS = {
    motion: true,
    accent: 'green',
    zoom: '1',
    radius: 'normal',
    alwaysOnTop: false,
    notify: true,
    sound: false,
    haptics: true,
    onExists: 'ask',
    downloadDir: null,
  };
  const settings = { ...DEFAULTS, ...Store.getObject(KEY) };
  const save = () => Store.set(KEY, settings);

  const effects = {
    motion: () => document.documentElement.classList.toggle('no-motion', !settings.motion),
    accent: () => Theme.applyAccent(settings.accent),
    radius: () => Theme.applyRadius(settings.radius),
    zoom: () => api && api.setZoom(settings.zoom),
    alwaysOnTop: () => api && api.setAlwaysOnTop(settings.alwaysOnTop),
    onExists: () => api && api.setOnExistsPolicy(settings.onExists),
    downloadDir: () => {
      if (api && settings.downloadDir) api.setDownloadDir(settings.downloadDir);
    },
  };

  function change(key, value) {
    settings[key] = value;
    save();
    if (effects[key]) effects[key]();
    syncControls();
  }

  // --- Přepínače [data-setting] ---
  document.querySelectorAll('input.switch[data-setting]').forEach((el) =>
    el.addEventListener('change', () => change(el.dataset.setting, el.checked))
  );

  // --- Výběr z možností .segmented[data-setting] ---
  document.querySelectorAll('.segmented[data-setting]').forEach((group) =>
    group.addEventListener('click', (e) => {
      const b = e.target.closest('button[data-value]');
      if (b) change(group.dataset.setting, b.dataset.value);
    })
  );

  // --- Barvy zvýraznění ---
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
    document.querySelectorAll('input.switch[data-setting]').forEach((el) => {
      el.checked = Boolean(settings[el.dataset.setting]);
    });
    document.querySelectorAll('.segmented[data-setting], .swatches').forEach((group) => {
      const key = group.dataset.setting || 'accent';
      group.querySelectorAll('[data-value]').forEach((b) =>
        b.setAttribute('aria-checked', String(b.dataset.value === String(settings[key])))
      );
    });
  }

  // --- Identita počítače ---
  const nameInput = $('set-device-name');
  const roomInput = $('set-room-code');
  let nameTimer = null;

  function renderIdentity(info) {
    if (!info) return;
    if (document.activeElement !== nameInput) nameInput.value = info.deviceName || '';
    if (document.activeElement !== roomInput) roomInput.value = info.roomCode || '';
    $('set-dropr-id').textContent = info.droprId || '–';
    $('set-fp-short').textContent = UI.shortFp(info.fingerprintHex);
    $('set-fp-short').title = info.fingerprintHex || '';
    $('set-endpoint').textContent =
      info.port > 0 ? `${info.localIp}:${info.port}` : info.localIp || '–';
    if (info.downloadDir && !settings.downloadDir) {
      defaultDir = info.downloadDir;
      showDir();
    }
  }

  nameInput.addEventListener('input', () => {
    const val = nameInput.value.trim();
    if (!val || !api) return;
    clearTimeout(nameTimer);
    nameTimer = setTimeout(() => api.setDeviceName(val), 350);
  });

  $('set-copy-id').addEventListener('click', () => {
    UI.copyText(DroprApp.getState().info.droprId, 'Dropr ID zkopírováno');
  });
  $('set-copy-fp').addEventListener('click', () => {
    UI.copyText(DroprApp.getState().info.fingerprintHex, 'SHA-256 otisk zkopírován');
  });
  $('set-room-save').addEventListener('click', async () => {
    if (!api) return;
    const saved = await api.setRoomCode(roomInput.value.trim());
    roomInput.value = saved || '';
    DroprApp.refreshInfo({ roomCode: saved || '' });
    UI.toast(saved ? `Místnost ${saved} aktivní` : 'Filtr místnosti vypnut', 'ok', 2000);
  });

  // --- Postranní panel ---
  const swCollapsed = $('set-collapsed');
  swCollapsed.checked = Sidebar.isCollapsed();
  swCollapsed.addEventListener('change', () => Sidebar.setCollapsed(swCollapsed.checked));
  document.addEventListener('sidebar:change', (e) => { swCollapsed.checked = e.detail.collapsed; });
  $('set-reset-width').addEventListener('click', Sidebar.resetWidth);

  const swAutoClip = $('set-auto-copy-clipboard');
  if (swAutoClip) {
    swAutoClip.addEventListener('change', async () => {
      if (!api || !api.setAutoCopyClipboard) return;
      const saved = await api.setAutoCopyClipboard(swAutoClip.checked);
      swAutoClip.checked = Boolean(saved);
      UI.toast(saved ? 'Automatické kopírování schránky zapnuto' : 'Automatické kopírování vypnuto', 'info', 1800);
    });
  }

  // --- Složka pro přijaté soubory ---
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
    if (picked) {
      change('downloadDir', picked);
      showDir();
    }
  });
  $('set-dir-open').addEventListener('click', () => {
    if (api && currentDir()) api.openFolder(currentDir());
  });

  // --- Obnovení výchozího nastavení (dvoukrokové) ---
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
    if (api) {
      api.setZoom(1);
      api.setAlwaysOnTop(false);
      api.setOnExistsPolicy('ask');
      api.setRoomCode('');
      if (defaultDir) api.setDownloadDir(defaultDir);
    }
    location.reload();
  });

  // --- O aplikaci ---
  if (api) {
    $('about-electron').textContent = api.electronVersion || '–';
    api.getVersion().then((v) => { $('about-version').textContent = v; }).catch(() => {});
    api.getDefaultDownloadDir().then((d) => {
      defaultDir = d;
      showDir();
    }).catch(() => {});
  }

  let autoCopySynced = false;
  document.addEventListener('dropr:state', (e) => {
    renderIdentity(e.detail.info);
    if (swAutoClip && !autoCopySynced && typeof e.detail.autoCopyClipboard === 'boolean') {
      swAutoClip.checked = e.detail.autoCopyClipboard;
      autoCopySynced = true;
    }
  });

  // --- Start ---
  Object.keys(effects).forEach((key) => {
    if (settings[key] !== DEFAULTS[key] || key === 'onExists') effects[key]();
  });
  syncControls();
  showDir();
  renderIdentity(DroprApp.getState().info);
})();
