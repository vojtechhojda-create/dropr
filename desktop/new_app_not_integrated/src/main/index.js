const { app, BrowserWindow, Menu } = require('electron');
const { createMainWindow } = require('./window');
const { registerIpc } = require('./ipc');

app.setName('Dropr');
Menu.setApplicationMenu(null); // bez výchozí nabídky Electronu

app.whenReady().then(() => {
  registerIpc();
  createMainWindow();
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createMainWindow();
  });
});

app.on('window-all-closed', () => app.quit());
