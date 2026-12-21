'use strict';

const { app, ipcMain, dialog, shell, BrowserWindow, Notification } = require('electron');
const path = require('path');
const fs = require('fs');
const os = require('os');
const { DroprProtocol, parseAnyDroprLink } = require('./protocol');
const { DroprMdns } = require('./mdns');
const { BrowserShareServer } = require('./browser-share');
const { renderQrSvg } = require('./qr');

function loadAppConfig(configDir) {
  try {
    const file = path.join(configDir, 'config.json');
    if (fs.existsSync(file)) return JSON.parse(fs.readFileSync(file, 'utf8')) || {};
  } catch {}
  return {};
}

function saveAppConfig(configDir, data) {
  try {
    fs.mkdirSync(configDir, { recursive: true });
    fs.writeFileSync(path.join(configDir, 'config.json'), JSON.stringify(data, null, 2));
  } catch {}
}

function registerIpc(getMainWindow) {
  const configDir = path.join(app.getPath('userData'), 'dropr-core');
  const savedCfg = loadAppConfig(configDir);
  const defaultDownloadDir = path.join(app.getPath('downloads'), 'Dropr');
  const initialDownloadDir =
    typeof savedCfg.downloadDir === 'string' && savedCfg.downloadDir.trim()
      ? savedCfg.downloadDir
      : defaultDownloadDir;
  const initialName =
    typeof savedCfg.deviceName === 'string' && savedCfg.deviceName.trim()
      ? savedCfg.deviceName
      : os.hostname() || 'PC';

  let onExistsPolicy = ['ask', 'rename', 'overwrite'].includes(savedCfg.onExists) ? savedCfg.onExists : 'ask';
  let roomCode = typeof savedCfg.roomCode === 'string' ? savedCfg.roomCode : '';

  const pendingPrompts = new Map();
  let promptSeq = 0;

  const sendToUi = (channel, payload) => {
    const win = getMainWindow();
    if (win && !win.isDestroyed()) {
      win.webContents.send(channel, payload);
    }
  };

  const askUi = (kind, data, fallbackValue, timeoutMs = 60000) => {
    const win = getMainWindow();
    if (!win || win.isDestroyed()) return Promise.resolve(fallbackValue);
    const id = `prompt-${++promptSeq}`;
    return new Promise((resolve) => {
      const timer = setTimeout(() => {
        if (pendingPrompts.delete(id)) resolve(fallbackValue);
      }, timeoutMs);
      pendingPrompts.set(id, {
        resolve: (val) => {
          clearTimeout(timer);
          resolve(val);
        },
      });
      if (win.isMinimized()) win.restore();
      win.focus();
      sendToUi('dropr:prompt', { id, kind, ...data });
    });
  };

  let mdns = null;

  const protocol = new DroprProtocol({
    configDir,
    downloadDir: initialDownloadDir,
    deviceName: initialName,
    listener: {
      confirmPairing: (data) => askUi('pairing', data, false, 70000),
      confirmIncomingFile: (data) => askUi('incoming', data, false, 70000),
      confirmOverwrite: (data) => askUi('overwrite', data, 'rename', 45000),
      getOnExists: () => onExistsPolicy,
      onProgress: (progress) => sendToUi('dropr:progress', progress),
      onTransferFinished: (info) => sendToUi('dropr:finished', info),
      onPeersChanged: (peers) => sendToUi('dropr:peers', peers),
      onHistoryChanged: (history) => sendToUi('dropr:history', history),
      onStatus: (message) => sendToUi('dropr:status', { message }),
    },
  });

  const browserShare = new BrowserShareServer({
    onStateChange: (state) => sendToUi('dropr:browser-share', state),
  });

  const buildNearbyList = () => {
    if (!mdns) return [];
    const pairedIds = new Set(protocol.getPairedPeers().map((p) => p.droprId));
    return mdns
      .getPeers()
      .filter((p) => !pairedIds.has(p.droprId))
      .filter((p) => !roomCode || (p.roomCode && p.roomCode === roomCode));
  };

  const syncEndpointsFromMdns = (discovered) => {
    for (const p of discovered) {
      protocol.updatePeerEndpoint(p.droprId, p.host, p.port);
    }
    sendToUi('dropr:nearby', {
      nearby: buildNearbyList(),
      discoveredIds: discovered.map((p) => p.droprId),
    });
  };

  // Start mTLS server + mDNS
  protocol
    .startServer()
    .then((port) => {
      mdns = new DroprMdns({
        droprId: protocol.droprId,
        deviceName: protocol.deviceName,
        port,
        roomCode: roomCode || null,
        onPeersChanged: syncEndpointsFromMdns,
      });
      mdns.start();
      sendToUi('dropr:info', { ...protocol.getInfo(), roomCode });
    })
    .catch((err) => {
      sendToUi('dropr:status', { message: `Nepodařilo se spustit server: ${err.message}`, error: true });
    });

  // --- Základní aplikace ---
  ipcMain.handle('app:version', () => app.getVersion());
  ipcMain.handle('app:default-download-dir', () => defaultDownloadDir);

  ipcMain.handle('dialog:pick-folder', async (e, current) => {
    const win = BrowserWindow.fromWebContents(e.sender);
    const res = await dialog.showOpenDialog(win, {
      properties: ['openDirectory', 'createDirectory'],
      defaultPath: typeof current === 'string' && current ? current : undefined,
    });
    return res.canceled || !res.filePaths[0] ? null : res.filePaths[0];
  });

  ipcMain.handle('dialog:pick-files', async (e) => {
    const win = BrowserWindow.fromWebContents(e.sender);
    const res = await dialog.showOpenDialog(win, {
      properties: ['openFile', 'multiSelections'],
    });
    return res.canceled ? [] : res.filePaths;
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

  ipcMain.handle('shell:open-file', async (_e, filePath) => {
    if (typeof filePath !== 'string' || !filePath || !fs.existsSync(filePath)) return false;
    return (await shell.openPath(filePath)) === '';
  });

  ipcMain.handle('shell:show-in-folder', (_e, filePath) => {
    if (typeof filePath !== 'string' || !filePath) return false;
    if (fs.existsSync(filePath)) {
      shell.showItemInFolder(filePath);
      return true;
    }
    const dir = path.dirname(filePath);
    if (fs.existsSync(dir)) {
      shell.openPath(dir);
      return true;
    }
    return false;
  });

  ipcMain.handle('window:set-always-on-top', (e, on) => {
    const win = BrowserWindow.fromWebContents(e.sender);
    if (win) win.setAlwaysOnTop(Boolean(on));
  });

  ipcMain.handle('app:notify', (_e, { title, body } = {}) => {
    try {
      if (Notification.isSupported()) {
        new Notification({
          title: String(title || 'Dropr'),
          body: String(body || ''),
          silent: true,
        }).show();
      }
    } catch {}
  });

  // --- Dropr Core IPC ---
  ipcMain.handle('dropr:get-state', () => {
    const discovered = mdns ? mdns.getPeers() : [];
    return {
      info: { ...protocol.getInfo(), roomCode },
      peers: protocol.getPairedPeers(),
      nearby: buildNearbyList(),
      discoveredIds: discovered.map((p) => p.droprId),
      history: protocol.getHistory(),
      browserShare: browserShare.getState(),
      onExists: onExistsPolicy,
    };
  });

  const persistCfg = () => {
    saveAppConfig(configDir, {
      deviceName: protocol.deviceName,
      downloadDir: protocol.downloadDir,
      onExists: onExistsPolicy,
      roomCode,
    });
  };

  ipcMain.handle('dropr:set-device-name', (_e, name) => {
    if (typeof name !== 'string' || !name.trim()) return protocol.getInfo();
    protocol.setDeviceName(name);
    if (mdns) mdns.setDeviceName(protocol.deviceName);
    persistCfg();
    const info = { ...protocol.getInfo(), roomCode };
    sendToUi('dropr:info', info);
    return info;
  });

  ipcMain.handle('dropr:set-download-dir', (_e, dir) => {
    if (typeof dir !== 'string' || !dir.trim()) return protocol.getInfo();
    protocol.setDownloadDir(dir);
    persistCfg();
    const info = { ...protocol.getInfo(), roomCode };
    sendToUi('dropr:info', info);
    return info;
  });

  ipcMain.handle('dropr:set-on-exists', (_e, policy) => {
    if (['ask', 'rename', 'overwrite'].includes(policy)) {
      onExistsPolicy = policy;
      persistCfg();
    }
    return onExistsPolicy;
  });

  ipcMain.handle('dropr:set-room-code', (_e, code) => {
    const clean = typeof code === 'string' ? code.replace(/-/g, '').trim().toUpperCase() : '';
    roomCode = clean.length === 6 ? clean : '';
    if (mdns) mdns.setRoomCode(roomCode || null);
    persistCfg();
    sendToUi('dropr:nearby', {
      nearby: buildNearbyList(),
      discoveredIds: mdns ? mdns.getPeers().map((p) => p.droprId) : [],
    });
    return roomCode;
  });

  ipcMain.handle('dropr:rescan', () => {
    if (mdns) {
      mdns.announceNow();
      mdns.queryNow();
    }
    const info = { ...protocol.getInfo(), roomCode };
    sendToUi('dropr:info', info);
    return {
      info,
      nearby: buildNearbyList(),
      discoveredIds: mdns ? mdns.getPeers().map((p) => p.droprId) : [],
    };
  });

  ipcMain.handle('dropr:create-pairing-ticket', () => {
    const ticket = protocol.createPairingTicket();
    return {
      ...ticket,
      qrSvg: renderQrSvg(ticket.uri),
    };
  });

  ipcMain.handle('dropr:render-qr', (_e, text) => {
    try {
      return { ok: true, svg: renderQrSvg(String(text || '')) };
    } catch (err) {
      return { ok: false, error: err.message };
    }
  });

  ipcMain.handle('dropr:parse-link', (_e, raw) => parseAnyDroprLink(String(raw || '')));

  ipcMain.handle('dropr:initiate-pairing', async (_e, { host, port, token } = {}) => {
    try {
      const res = await protocol.initiatePairing(host, port, token);
      if (mdns) {
        sendToUi('dropr:nearby', {
          nearby: buildNearbyList(),
          discoveredIds: mdns.getPeers().map((p) => p.droprId),
        });
      }
      return res;
    } catch (err) {
      return { ok: false, error: err.message };
    }
  });

  ipcMain.handle('dropr:respond-prompt', (_e, { id, response } = {}) => {
    const entry = pendingPrompts.get(id);
    if (entry) {
      pendingPrompts.delete(id);
      entry.resolve(response);
      return true;
    }
    return false;
  });

  ipcMain.handle('dropr:update-peer', (_e, { peerId, patch } = {}) => {
    if (typeof peerId !== 'string' || !patch || typeof patch !== 'object') return null;
    return protocol.updatePeer(peerId, patch);
  });

  ipcMain.handle('dropr:forget-peer', (_e, peerId) => {
    if (typeof peerId !== 'string') return;
    protocol.forgetPeer(peerId);
    if (mdns) {
      sendToUi('dropr:nearby', {
        nearby: buildNearbyList(),
        discoveredIds: mdns.getPeers().map((p) => p.droprId),
      });
    }
  });

  ipcMain.handle('dropr:send-files', async (_e, { peerId, filePaths } = {}) => {
    if (typeof peerId !== 'string' || !Array.isArray(filePaths) || filePaths.length === 0) {
      return { ok: false, error: 'Nevybrány žádné soubory.' };
    }
    const valid = filePaths.filter((f) => typeof f === 'string' && fs.existsSync(f));
    if (valid.length === 0) return { ok: false, error: 'Soubory nebyly nalezeny.' };
    const discovered = mdns ? mdns.getPeers().find((p) => p.droprId === peerId) : null;
    try {
      const results = await protocol.sendFiles(peerId, valid, {
        overrideHost: discovered ? discovered.host : null,
        overridePort: discovered ? discovered.port : null,
      });
      return { ok: results.every((r) => r.ok), results };
    } catch (err) {
      return { ok: false, error: err.message };
    }
  });

  ipcMain.handle('dropr:send-text', async (_e, { peerId, text } = {}) => {
    if (typeof peerId !== 'string' || typeof text !== 'string' || !text.trim()) {
      return { ok: false, error: 'Prázdná zpráva.' };
    }
    const discovered = mdns ? mdns.getPeers().find((p) => p.droprId === peerId) : null;
    try {
      const results = await protocol.sendTextNote(peerId, text, {
        overrideHost: discovered ? discovered.host : null,
        overridePort: discovered ? discovered.port : null,
      });
      return { ok: results.every((r) => r.ok), results };
    } catch (err) {
      return { ok: false, error: err.message };
    }
  });

  ipcMain.handle('dropr:download-link', async (_e, url) => {
    try {
      return await protocol.downloadBrowserQrLink(String(url || ''));
    } catch (err) {
      return { ok: false, error: err.message };
    }
  });

  ipcMain.handle('dropr:cancel-transfer', () => {
    protocol.cancelActiveTransfer();
    return true;
  });

  ipcMain.handle('dropr:remove-history', (_e, id) => {
    protocol.removeHistoryEntry(String(id || ''));
  });

  ipcMain.handle('dropr:clear-history', () => {
    protocol.clearHistory();
  });

  ipcMain.handle('dropr:browser-share-start', async (_e, filePath) => {
    try {
      const state = await browserShare.start(String(filePath || ''));
      return { ...state, qrSvg: state.url ? renderQrSvg(state.url) : '' };
    } catch (err) {
      return { active: false, status: 'error', error: err.message };
    }
  });

  ipcMain.handle('dropr:browser-share-stop', async () => {
    await browserShare.stop();
    return browserShare.getState();
  });

  return {
    shutdown: async () => {
      for (const entry of pendingPrompts.values()) entry.resolve(false);
      pendingPrompts.clear();
      if (mdns) mdns.stop();
      await browserShare.stop();
      await protocol.stopServer();
    },
  };
}

module.exports = { registerIpc };
