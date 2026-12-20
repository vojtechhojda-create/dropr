const { contextBridge, ipcRenderer, webFrame } = require('electron');

// Bezpečný most do UI – jen konkrétní funkce, žádný přímý přístup k Node
contextBridge.exposeInMainWorld('dropr', {
  electronVersion: process.versions.electron,
  getVersion: () => ipcRenderer.invoke('app:version'),
  getDefaultDownloadDir: () => ipcRenderer.invoke('app:default-download-dir'),
  pickFolder: (current) => ipcRenderer.invoke('dialog:pick-folder', current),
  openFolder: (dir) => ipcRenderer.invoke('shell:open-folder', dir),
  setAlwaysOnTop: (on) => ipcRenderer.invoke('window:set-always-on-top', on),
  setZoom: (factor) => webFrame.setZoomFactor(Number(factor) || 1),
});
