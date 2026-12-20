const { BrowserWindow, app } = require('electron');
const path = require('path');
const { loadState, saveState } = require('./window-state');
const { applyAppIcon } = require('./app-icon');

const BG = '#0b100d';

function createMainWindow() {
  const state = loadState(app.getPath('userData'));

  const win = new BrowserWindow({
    title: 'Dropr',
    width: state.width,
    height: state.height,
    x: state.x,
    y: state.y,
    minWidth: 720,
    minHeight: 480,
    backgroundColor: BG,
    show: false,
    // Nativní okno (změna velikosti, snap, maximalizace) + vlastní vzhled lišty
    titleBarStyle: 'hidden',
    titleBarOverlay: { color: BG, symbolColor: '#8a9a90', height: 40 },
    webPreferences: {
      preload: path.join(__dirname, '..', 'preload', 'index.js'),
      contextIsolation: true,
      nodeIntegration: false,
      spellcheck: false,
    },
  });

  if (state.maximized) win.maximize();
  applyAppIcon(win, path.join(__dirname, '..', 'renderer', 'icon.svg')); // ikona okna z icon.svg

  // Okno se ukáže až po vykreslení (bez bliknutí); záloha, kdyby událost nepřišla
  const showFallback = setTimeout(() => {
    if (!win.isDestroyed() && !win.isVisible()) win.show();
  }, 3000);
  win.once('ready-to-show', () => {
    clearTimeout(showFallback);
    win.show();
  });

  // Bezpečnost: žádná nová okna ani navigace pryč z aplikace
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  win.webContents.on('will-navigate', (e) => e.preventDefault());

  // Vývojářské nástroje (F12) jen při vývoji
  if (!app.isPackaged) {
    win.webContents.on('before-input-event', (_e, input) => {
      if (input.type === 'keyDown' && input.key === 'F12') win.webContents.toggleDevTools();
    });
  }

  win.webContents.on('did-fail-load', (_e, code, desc) => console.error('Načtení UI selhalo:', code, desc));
  win.loadFile(path.join(__dirname, '..', 'renderer', 'index.html')).catch((err) => {
    console.error('Chyba při načítání UI:', err);
  });

  // Pamatování velikosti a polohy okna
  let timer = null;
  const persist = () => {
    clearTimeout(timer);
    timer = setTimeout(() => saveState(app.getPath('userData'), win), 400);
  };
  win.on('resize', persist);
  win.on('move', persist);
  win.on('close', () => saveState(app.getPath('userData'), win));

  return win;
}

module.exports = { createMainWindow };
