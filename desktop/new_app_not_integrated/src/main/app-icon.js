const { BrowserWindow, app } = require('electron');
const fs = require('fs');
const path = require('path');
const { pathToFileURL } = require('url');

// Vykreslí SVG ikonu do obrázku (Windows neumí SVG jako ikonu okna).
// SVG se vloží do stránky a natáhne na celé okno, takže funguje bez ohledu
// na to, jakou velikost (width/height) má ikona v souboru nastavenou.
async function renderIcon(svgPath, size = 256) {
  const page = path.join(app.getPath('temp'), 'dropr-icon-render.html');
  fs.writeFileSync(
    page,
    `<!doctype html><meta charset="utf-8"><body style="margin:0;background:transparent;overflow:hidden">` +
      `<img src="${pathToFileURL(svgPath).href}" style="display:block;width:100vw;height:100vh">`
  );
  const off = new BrowserWindow({
    show: false,
    width: size,
    height: size,
    useContentSize: true,
    frame: false,
    transparent: true,
    resizable: false,
    webPreferences: { sandbox: true },
  });
  try {
    await off.loadFile(page);
    await new Promise((r) => setTimeout(r, 200));
    return await off.webContents.capturePage();
  } finally {
    off.destroy();
    fs.rm(page, () => {});
  }
}

async function applyAppIcon(win, svgPath) {
  try {
    const img = await renderIcon(svgPath);
    if (!img.isEmpty() && !win.isDestroyed()) win.setIcon(img);
  } catch (err) {
    console.error('Ikonu se nepodařilo načíst:', err);
  }
}

module.exports = { renderIcon, applyAppIcon };
