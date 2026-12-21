const { app, BrowserWindow, Menu } = require('electron');
const { createMainWindow } = require('./window');
const { registerIpc } = require('./ipc');

app.setName('Dropr');
Menu.setApplicationMenu(null); // bez výchozí nabídky Electronu

let mainWindow = null;
let ipcController = null;

app.whenReady().then(() => {
  ipcController = registerIpc(() => mainWindow);
  mainWindow = createMainWindow();
  mainWindow.on('closed', () => { mainWindow = null; });

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) {
      mainWindow = createMainWindow();
      mainWindow.on('closed', () => { mainWindow = null; });
    }
  });
});

app.on('before-quit', () => {
  if (ipcController) ipcController.shutdown().catch(() => {});
});

app.on('window-all-closed', () => app.quit());
