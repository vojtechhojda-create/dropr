const { app, ipcMain, dialog, shell, BrowserWindow } = require('electron');
const path = require('path');
const fs = require('fs');

function registerIpc() {
  ipcMain.handle('app:version', () => app.getVersion());

  ipcMain.handle('app:default-download-dir', () => path.join(app.getPath('downloads'), 'Dropr'));

  ipcMain.handle('dialog:pick-folder', async (e, current) => {
    const win = BrowserWindow.fromWebContents(e.sender);
    const res = await dialog.showOpenDialog(win, {
      properties: ['openDirectory', 'createDirectory'],
      defaultPath: typeof current === 'string' && current ? current : undefined,
    });
    return res.canceled || !res.filePaths[0] ? null : res.filePaths[0];
  });

  ipcMain.handle('shell:open-folder', async (_e, dir) => {
    if (typeof dir !== 'string' || !dir) return false;
    try {
      fs.mkdirSync(dir, { recursive: true });
    } catch {
      return false;
    }
    return (await shell.openPath(dir)) === '';
  });

  ipcMain.handle('window:set-always-on-top', (e, on) => {
    const win = BrowserWindow.fromWebContents(e.sender);
    if (win) win.setAlwaysOnTop(Boolean(on));
  });
}

module.exports = { registerIpc };
