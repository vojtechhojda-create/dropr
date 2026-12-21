const { contextBridge, ipcRenderer, webFrame, webUtils } = require('electron');

function subscribe(channel, handler) {
  const wrapped = (_event, payload) => handler(payload);
  ipcRenderer.on(channel, wrapped);
  return () => ipcRenderer.removeListener(channel, wrapped);
}

// Bezpečný most do UI – jen konkrétní funkce, žádný přímý přístup k Node
contextBridge.exposeInMainWorld('dropr', {
  electronVersion: process.versions.electron,
  getVersion: () => ipcRenderer.invoke('app:version'),
  getDefaultDownloadDir: () => ipcRenderer.invoke('app:default-download-dir'),
  getPathForFile: (file) => {
    try { return webUtils.getPathForFile(file); } catch { return ''; }
  },
  pickFolder: (current) => ipcRenderer.invoke('dialog:pick-folder', current),
  pickFiles: () => ipcRenderer.invoke('dialog:pick-files'),
  openFolder: (dir) => ipcRenderer.invoke('shell:open-folder', dir),
  openFile: (filePath) => ipcRenderer.invoke('shell:open-file', filePath),
  showInFolder: (filePath) => ipcRenderer.invoke('shell:show-in-folder', filePath),
  setAlwaysOnTop: (on) => ipcRenderer.invoke('window:set-always-on-top', on),
  setZoom: (factor) => webFrame.setZoomFactor(Number(factor) || 1),
  showNotification: (opts) => ipcRenderer.invoke('app:notify', opts),

  // Identita a nastavení enginu
  getState: () => ipcRenderer.invoke('dropr:get-state'),
  setDeviceName: (name) => ipcRenderer.invoke('dropr:set-device-name', name),
  setDownloadDir: (dir) => ipcRenderer.invoke('dropr:set-download-dir', dir),
  setOnExistsPolicy: (policy) => ipcRenderer.invoke('dropr:set-on-exists', policy),
  setRoomCode: (code) => ipcRenderer.invoke('dropr:set-room-code', code),
  rescanNetwork: () => ipcRenderer.invoke('dropr:rescan'),

  // Párování a QR
  createPairingTicket: () => ipcRenderer.invoke('dropr:create-pairing-ticket'),
  renderQrSvg: (text) => ipcRenderer.invoke('dropr:render-qr', text),
  parseLink: (raw) => ipcRenderer.invoke('dropr:parse-link', raw),
  initiatePairing: (host, port, token) => ipcRenderer.invoke('dropr:initiate-pairing', { host, port, token }),
  respondPrompt: (id, response) => ipcRenderer.invoke('dropr:respond-prompt', { id, response }),

  // Zařízení
  updatePeer: (peerId, patch) => ipcRenderer.invoke('dropr:update-peer', { peerId, patch }),
  forgetPeer: (peerId) => ipcRenderer.invoke('dropr:forget-peer', peerId),

  // Přenosy
  sendFiles: (peerId, filePaths) => ipcRenderer.invoke('dropr:send-files', { peerId, filePaths }),
  sendToAll: (filePaths) => ipcRenderer.invoke('dropr:send-to-all', { filePaths }),
  sendText: (peerId, text) => ipcRenderer.invoke('dropr:send-text', { peerId, text }),
  sendClipboard: (peerId) => ipcRenderer.invoke('dropr:send-clipboard', { peerId }),
  writeClipboard: (text) => ipcRenderer.invoke('dropr:write-clipboard', text),
  setAutoCopyClipboard: (enabled) => ipcRenderer.invoke('dropr:set-auto-copy-clipboard', enabled),
  downloadBrowserLink: (url) => ipcRenderer.invoke('dropr:download-link', url),
  pauseTransfer: () => ipcRenderer.invoke('dropr:pause-transfer'),
  resumeTransfer: () => ipcRenderer.invoke('dropr:resume-transfer'),
  cancelTransfer: () => ipcRenderer.invoke('dropr:cancel-transfer'),

  // Historie přijatých souborů
  removeHistory: (id) => ipcRenderer.invoke('dropr:remove-history', id),
  clearHistory: () => ipcRenderer.invoke('dropr:clear-history'),

  // Browser QR Share server (PC -> telefon bez aplikace)
  startBrowserShare: (filePath) => ipcRenderer.invoke('dropr:browser-share-start', filePath),
  stopBrowserShare: () => ipcRenderer.invoke('dropr:browser-share-stop'),

  // Monitor sítě, propustnosti a pokročilá diagnostika
  getMonitorSnapshot: () => ipcRenderer.invoke('monitor:get-snapshot'),
  setThrottleLimit: (bps) => ipcRenderer.invoke('monitor:set-throttle', bps),
  runBenchmark: (opts) => ipcRenderer.invoke('monitor:run-benchmark', opts),
  probePeer: (host, port) => ipcRenderer.invoke('monitor:probe-peer', { host, port }),
  clearMonitorStats: () => ipcRenderer.invoke('monitor:clear-stats'),
  exportMonitorLog: (format) => ipcRenderer.invoke('monitor:export-log', format),

  // Události z hlavního procesu
  onPeers: (cb) => subscribe('dropr:peers', cb),
  onNearby: (cb) => subscribe('dropr:nearby', cb),
  onHistory: (cb) => subscribe('dropr:history', cb),
  onProgress: (cb) => subscribe('dropr:progress', cb),
  onTransferFinished: (cb) => subscribe('dropr:finished', cb),
  onPrompt: (cb) => subscribe('dropr:prompt', cb),
  onStatus: (cb) => subscribe('dropr:status', cb),
  onBrowserShare: (cb) => subscribe('dropr:browser-share', cb),
  onInfo: (cb) => subscribe('dropr:info', cb),
  onTelemetry: (cb) => subscribe('dropr:telemetry', cb),
  onClipboardReceived: (cb) => subscribe('dropr:clipboard-received', cb),
});
