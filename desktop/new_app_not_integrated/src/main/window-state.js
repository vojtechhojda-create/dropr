const fs = require('fs');
const path = require('path');

const DEFAULTS = { width: 1100, height: 700, x: undefined, y: undefined, maximized: false };
const file = (dir) => path.join(dir, 'window-state.json');

function loadState(dir) {
  try {
    const s = JSON.parse(fs.readFileSync(file(dir), 'utf8'));
    return { ...DEFAULTS, ...s };
  } catch {
    return { ...DEFAULTS };
  }
}

function saveState(dir, win) {
  if (win.isDestroyed() || win.isMinimized()) return;
  const maximized = win.isMaximized();
  const b = maximized ? loadState(dir) : win.getBounds();
  try {
    fs.writeFileSync(file(dir), JSON.stringify({ width: b.width, height: b.height, x: b.x, y: b.y, maximized }));
  } catch {
    /* nevadí, příště se použijí výchozí hodnoty */
  }
}

module.exports = { loadState, saveState };
