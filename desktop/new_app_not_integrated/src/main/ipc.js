'use strict';

const { app, ipcMain, dialog, shell, BrowserWindow, Notification, clipboard } = require('electron');
const path = require('path');
const fs = require('fs');
const os = require('os');
const { DroprProtocol, parseAnyDroprLink } = require('./protocol');
const { DroprMdns } = require('./mdns');
const { BrowserShareServer } = require('./browser-share');
const { renderQrSvg } = require('./qr');
const { NetworkMonitor } = require('./network-monitor');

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
  let autoCopyClipboard = Boolean(savedCfg.autoCopyClipboard);
  const initialThrottleBps = Math.max(0, Number(savedCfg.throttleLimitBps) || 0);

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

  const monitor = new NetworkMonitor({
    throttleLimitBps: initialThrottleBps,
    onTelemetry: (snapshot) => sendToUi('dropr:telemetry', snapshot),
  });
  monitor.start(1000);

  const protocol = new DroprProtocol({
    configDir,
    downloadDir: initialDownloadDir,
    deviceName: initialName,
    listener: {
      confirmPairing: (data) => askUi('pairing', data, false, 70000),
      confirmIncomingFile: (data) => askUi('incoming', data, false, 70000),
      confirmOverwrite: (data) => askUi('overwrite', data, 'rename', 45000),
      getOnExists: () => onExistsPolicy,
      onBytes: (dir, bytes) => monitor.recordBytes(dir, bytes),
      applyThrottle: (bytes) => monitor.applyThrottle(bytes),
      onProgress: (progress) => {
        monitor.setActiveTransfer(progress);
        sendToUi('dropr:progress', progress);
      },
      onTransferFinished: (info) => {
        monitor.recordTransferFinished(info);
        sendToUi('dropr:finished', info);
        if (
          info &&
          info.ok &&
          info.incoming &&
          info.savedPath &&
          Number(info.sizeBytes) > 0 &&
          Number(info.sizeBytes) <= 65536 &&
          /^dropr-(note|clip|poznamka).*\.(txt)$/i.test(String(info.fileName || ''))
        ) {
          try {
            const text = fs.readFileSync(info.savedPath, 'utf8').trim();
            if (text) {
              if (autoCopyClipboard) clipboard.writeText(text);
              monitor.recordLog('transfer', `Přijat text ze schránky od ${info.peerName}${autoCopyClipboard ? ' (zkopírováno)' : ''}.`);
              sendToUi('dropr:clipboard-received', {
                text,
                peerName: info.peerName,
                fileName: info.fileName,
                autoCopied: autoCopyClipboard,
              });
            }
          } catch {}
        }
      },
      onPeersChanged: (peers) => sendToUi('dropr:peers', peers),
      onHistoryChanged: (history) => sendToUi('dropr:history', history),
      onStatus: (message) => {
        monitor.recordLog('system', message);
        sendToUi('dropr:status', { message });
      },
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
      monitor.recordLog('network', `mTLS 1.3 server běží na portu ${port}, mDNS vyhledávání aktivní.`);
      sendToUi('dropr:info', { ...protocol.getInfo(), roomCode });
    })
    .catch((err) => {
      monitor.recordLog('error', `Nepodařilo se spustit server: ${err.message}`);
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
      autoCopyClipboard,
    };
  });

  const persistCfg = () => {
    saveAppConfig(configDir, {
      deviceName: protocol.deviceName,
      downloadDir: protocol.downloadDir,
      onExists: onExistsPolicy,
      roomCode,
      autoCopyClipboard,
      throttleLimitBps: monitor.getThrottleLimitBps(),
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

  const getBroadcastTargets = () => {
    const discoveredList = mdns ? mdns.getPeers() : [];
    const discoveredMap = new Map(discoveredList.map((d) => [d.droprId, d]));
    return protocol
      .getPairedPeers()
      .filter((p) => p.trust !== 'block' && p.send !== false)
      .map((p) => {
        const live = discoveredMap.get(p.droprId);
        return {
          peerId: p.droprId,
          name: p.name,
          overrideHost: live ? live.host : null,
          overridePort: live ? live.port : null,
          reachable: Boolean(live || (p.lastHost && p.lastPort > 0)),
        };
      })
      .filter((t) => t.reachable);
  };

  ipcMain.handle('dropr:send-to-all', async (_e, { filePaths } = {}) => {
    if (!Array.isArray(filePaths) || filePaths.length === 0) {
      return { ok: false, error: 'Nevybrány žádné soubory.' };
    }
    const valid = filePaths.filter((f) => typeof f === 'string' && fs.existsSync(f));
    if (valid.length === 0) return { ok: false, error: 'Soubory nebyly nalezeny.' };
    const targets = getBroadcastTargets();
    if (targets.length === 0) return { ok: false, error: 'Žádné dostupné spárované zařízení.' };
    monitor.recordLog('transfer', `Hromadné odesílání ${valid.length} souborů do ${targets.length} zařízení.`);
    try {
      const outcomes = await protocol.sendToMultiplePeers(targets, valid);
      const sentCount = outcomes.filter((o) => o.ok).length;
      return { ok: sentCount === targets.length, sentCount, totalCount: targets.length, outcomes };
    } catch (err) {
      return { ok: false, error: err.message };
    }
  });

  ipcMain.handle('dropr:send-clipboard', async (_e, { peerId } = {}) => {
    const text = (clipboard.readText() || '').trim();
    if (!text) return { ok: false, error: 'Schránka je prázdná.' };
    if (text.length > 65536) return { ok: false, error: 'Text ve schránce je příliš dlouhý (max 64 kB).' };

    if (typeof peerId === 'string' && peerId) {
      const discovered = mdns ? mdns.getPeers().find((p) => p.droprId === peerId) : null;
      try {
        const results = await protocol.sendTextNote(peerId, text, {
          overrideHost: discovered ? discovered.host : null,
          overridePort: discovered ? discovered.port : null,
        });
        return { ok: results.every((r) => r.ok), sentCount: results.every((r) => r.ok) ? 1 : 0, totalCount: 1, results };
      } catch (err) {
        return { ok: false, error: err.message };
      }
    }

    const targets = getBroadcastTargets();
    if (targets.length === 0) return { ok: false, error: 'Žádné dostupné spárované zařízení.' };
    monitor.recordLog('transfer', `Sdílení schránky do ${targets.length} zařízení.`);
    try {
      const outcomes = await protocol.sendTextNoteToMultiplePeers(targets, text);
      const sentCount = outcomes.filter((o) => o.ok).length;
      return { ok: sentCount === targets.length, sentCount, totalCount: targets.length, outcomes };
    } catch (err) {
      return { ok: false, error: err.message };
    }
  });

  ipcMain.handle('dropr:write-clipboard', (_e, text) => {
    clipboard.writeText(String(text || ''));
    return true;
  });

  ipcMain.handle('dropr:set-auto-copy-clipboard', (_e, enabled) => {
    autoCopyClipboard = Boolean(enabled);
    persistCfg();
    return autoCopyClipboard;
  });

  ipcMain.handle('dropr:download-link', async (_e, url) => {
    try {
      return await protocol.downloadBrowserQrLink(String(url || ''));
    } catch (err) {
      return { ok: false, error: err.message };
    }
  });

  ipcMain.handle('dropr:pause-transfer', () => {
    const ok = protocol.pauseTransfer();
    monitor.recordLog('transfer', 'Přenos pozastaven.');
    return ok;
  });

  ipcMain.handle('dropr:resume-transfer', () => {
    const ok = protocol.resumeTransfer();
    if (ok) monitor.recordLog('transfer', 'Přenos pokračuje.');
    return ok;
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

  // --- Monitor sítě a výkonu ---
  ipcMain.handle('monitor:get-snapshot', () => monitor.getSnapshot());

  ipcMain.handle('monitor:set-throttle', (_e, limitBps) => {
    const applied = monitor.setThrottleLimitBps(limitBps);
    persistCfg();
    const snap = monitor.getSnapshot();
    sendToUi('dropr:telemetry', snap);
    return { ok: true, limitBps: applied, snapshot: snap };
  });

  ipcMain.handle('monitor:run-benchmark', async (_e, opts) => {
    try {
      const res = await monitor.runBenchmark(opts || {});
      sendToUi('dropr:telemetry', monitor.getSnapshot());
      return res;
    } catch (err) {
      monitor.recordLog('error', `Test propustnosti selhal: ${err.message}`);
      return { ok: false, error: err.message };
    }
  });

  ipcMain.handle('monitor:probe-peer', async (_e, { host, port } = {}) => {
    const res = await monitor.probePeer(host, port);
    sendToUi('dropr:telemetry', monitor.getSnapshot());
    return res;
  });

  ipcMain.handle('monitor:clear-stats', () => {
    monitor.clearStats();
    const snap = monitor.getSnapshot();
    sendToUi('dropr:telemetry', snap);
    return snap;
  });

  ipcMain.handle('monitor:export-log', async (e, format = 'csv') => {
    const win = BrowserWindow.fromWebContents(e.sender);
    const isJson = format === 'json';
    const stamp = new Date().toISOString().slice(0, 19).replace(/[:T]/g, '-');
    const res = await dialog.showSaveDialog(win, {
      title: 'Exportovat protokol sítě Dropr',
      defaultPath: path.join(app.getPath('downloads'), `dropr-monitor-${stamp}.${isJson ? 'json' : 'csv'}`),
      filters: [
        isJson
          ? { name: 'JSON', extensions: ['json'] }
          : { name: 'CSV', extensions: ['csv'] },
      ],
    });
    if (res.canceled || !res.filePath) return { ok: false, cancelled: true };
    try {
      const content = isJson
        ? JSON.stringify(monitor.getSnapshot(), null, 2)
        : monitor.formatLogsCsv();
      fs.writeFileSync(res.filePath, content, 'utf8');
      monitor.recordLog('system', `Protokol exportován do ${path.basename(res.filePath)}.`);
      return { ok: true, filePath: res.filePath };
    } catch (err) {
      return { ok: false, error: err.message };
    }
  });

  return {
    shutdown: async () => {
      monitor.stop();
      for (const entry of pendingPrompts.values()) entry.resolve(false);
      pendingPrompts.clear();
      if (mdns) mdns.stop();
      await browserShare.stop();
      await protocol.stopServer();
    },
  };
}

module.exports = { registerIpc };
