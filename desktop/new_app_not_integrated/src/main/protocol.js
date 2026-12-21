'use strict';

const tls = require('tls');
const http = require('http');
const https = require('https');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const os = require('os');
const {
  loadOrCreateIdentity,
  deriveSixDigitCode,
  constantTimeEqualsHex,
  publicKeyDerFromCertRaw,
  generateOneTimeToken,
  sha256Hex,
} = require('./x509');
const { DataStreamReader, writeUTF, writeLong, writeRawAsync } = require('./stream-codec');
const { findLocalLanIpv4 } = require('./mdns');

const CHUNK_SIZE_BYTES = 256 * 1024;
const MSG_PAIR = 'PAIR';
const MSG_OFFER = 'OFFER';
const MSG_ACCEPT = 'ACCEPT';
const MSG_ACCEPT_RESUME = 'ACCEPT_RESUME';
const MSG_DECLINE = 'DECLINE';
const MSG_DONE = 'DONE';
const MSG_FAIL = 'FAIL';
const SOCKET_TIMEOUT_MS = 75000;
const PAIR_TOKEN_TTL_MS = 2 * 60 * 1000;
const MAX_HISTORY_ITEMS = 200;

function sanitizeName(raw) {
  const s = String(raw || '').replace(/[\r\n\x00]/g, '').trim();
  if (!s) return os.hostname().slice(0, 32) || 'PC';
  return s.slice(0, 32);
}

function sanitizeFileName(raw) {
  const base = String(raw || '')
    .replace(/[\\/]/g, '_')
    .replace(/[\r\n\x00]/g, '')
    .trim();
  if (!base || base === '.' || base === '..') return 'soubor';
  return base.slice(0, 200);
}

function safeShaPrefix(sha) {
  const clean = String(sha || '').replace(/[^a-fA-F0-9]/g, '');
  return clean ? clean.slice(0, 16) : 'part';
}

function safeResumeOffset(existingBytes, totalBytes) {
  if (!existingBytes || existingBytes <= 0 || !totalBytes || totalBytes <= 0 || existingBytes >= totalBytes) {
    return 0;
  }
  return Math.floor(existingBytes / CHUNK_SIZE_BYTES) * CHUNK_SIZE_BYTES;
}

function uniqueDestination(dir, rawName) {
  const clean = sanitizeFileName(rawName);
  const candidate = path.join(dir, clean);
  if (!fs.existsSync(candidate)) return candidate;
  const ext = path.extname(clean);
  const stem = ext ? clean.slice(0, -ext.length) : clean;
  let i = 1;
  while (true) {
    const next = path.join(dir, `${stem} (${i})${ext}`);
    if (!fs.existsSync(next)) return next;
    i++;
  }
}

function computeSpeed(bytes, startMs) {
  const elapsedMs = Math.max(1, Date.now() - startMs);
  return Math.round((bytes * 1000) / elapsedMs);
}

function computeEtaSeconds(remainingBytes, bytesPerSecond) {
  if (!remainingBytes || remainingBytes <= 0 || !bytesPerSecond || bytesPerSecond <= 0) return null;
  return Math.max(0, Math.round(remainingBytes / bytesPerSecond));
}

function guessMimeType(filePath) {
  const ext = path.extname(filePath).toLowerCase();
  const map = {
    '.jpg': 'image/jpeg',
    '.jpeg': 'image/jpeg',
    '.png': 'image/png',
    '.webp': 'image/webp',
    '.gif': 'image/gif',
    '.svg': 'image/svg+xml',
    '.mp4': 'video/mp4',
    '.webm': 'video/webm',
    '.mp3': 'audio/mpeg',
    '.wav': 'audio/wav',
    '.pdf': 'application/pdf',
    '.txt': 'text/plain; charset=utf-8',
    '.md': 'text/markdown; charset=utf-8',
    '.json': 'application/json',
    '.zip': 'application/zip',
    '.apk': 'application/vnd.android.package-archive',
  };
  return map[ext] || 'application/octet-stream';
}

function parseFilenameFromContentDisposition(header) {
  if (!header || typeof header !== 'string') return 'dropr-download';
  const utfMatch = header.match(/filename\*\s*=\s*utf-8''([^;]+)/i);
  if (utfMatch) {
    try {
      return sanitizeFileName(decodeURIComponent(utfMatch[1].trim()));
    } catch {}
  }
  const simpleMatch = header.match(/filename\s*=\s*"?([^";]+)"?/i);
  if (simpleMatch) return sanitizeFileName(simpleMatch[1].trim());
  return 'dropr-download';
}

async function sha256FileHex(filePath) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash('sha256');
    const stream = fs.createReadStream(filePath, { highWaterMark: CHUNK_SIZE_BYTES });
    stream.on('data', (chunk) => hash.update(chunk));
    stream.on('end', () => resolve(hash.digest('hex')));
    stream.on('error', reject);
  });
}

function parsePairingUri(raw) {
  if (typeof raw !== 'string') return null;
  const trimmed = raw.trim();
  if (!trimmed.startsWith('dropr://pair?')) return null;
  try {
    const params = new URLSearchParams(trimmed.slice('dropr://pair?'.length));
    const id = (params.get('id') || '').trim();
    const token = (params.get('tok') || '').trim();
    if (!id || !token) return null;
    const name = sanitizeName(params.get('name') || id);
    const host = (params.get('host') || '').trim() || null;
    const portRaw = Number(params.get('port') || '0');
    const port = Number.isInteger(portRaw) && portRaw >= 1 && portRaw <= 65535 ? portRaw : null;
    return { type: 'pair', droprId: id, name, token, host, port };
  } catch {
    return null;
  }
}

function parseHotspotUri(raw) {
  if (typeof raw !== 'string') return null;
  const trimmed = raw.trim();
  if (!trimmed.startsWith('dropr://hs?')) return null;
  try {
    const params = new URLSearchParams(trimmed.slice('dropr://hs?'.length));
    const ssid = (params.get('s') || '').trim();
    const password = (params.get('p') || '').trim();
    const fingerprint = (params.get('fp') || '').trim();
    const token = (params.get('tok') || '').trim();
    const port = Number(params.get('port') || '0');
    if (!ssid || !password || !fingerprint || !token || port < 1 || port > 65535) return null;
    return { type: 'hotspot', ssid, password, fingerprint, token, port };
  } catch {
    return null;
  }
}

function parseAnyDroprLink(raw) {
  const pair = parsePairingUri(raw);
  if (pair) return pair;
  const hs = parseHotspotUri(raw);
  if (hs) return hs;
  if (typeof raw === 'string') {
    const trimmed = raw.trim();
    if (/^https?:\/\/\S+/i.test(trimmed)) {
      return { type: 'http', url: trimmed };
    }
  }
  return null;
}

class DroprProtocol {
  constructor({ configDir, downloadDir, deviceName, listener = {} }) {
    this.configDir = configDir;
    this.downloadDir = downloadDir;
    this.deviceName = sanitizeName(deviceName);
    this.listener = listener;
    this.peersPath = path.join(configDir, 'paired-peers.json');
    this.historyPath = path.join(configDir, 'received-history.json');

    fs.mkdirSync(configDir, { recursive: true });
    fs.mkdirSync(downloadDir, { recursive: true });

    this.identity = loadOrCreateIdentity(configDir, `Dropr-${this.deviceName}`);
    this.pairedPeers = [];
    this.history = [];
    this.server = null;
    this.listeningPort = -1;
    this.activePairingToken = null;
    this.activePairingExpiresAt = 0;

    this.cancelRequested = false;
    this.paused = false;
    this._pauseResolvers = [];
    this.lastProgress = null;
    this.activeSocket = null;
    this.activeRequest = null;
    this.activeResponse = null;

    this.loadPeers();
    this.loadHistory();
  }

  get droprId() { return this.identity.droprId; }
  get fingerprintHex() { return this.identity.fingerprintHex; }

  setDeviceName(name) {
    this.deviceName = sanitizeName(name);
  }

  setDownloadDir(dir) {
    if (typeof dir === 'string' && dir.trim()) {
      fs.mkdirSync(dir, { recursive: true });
      this.downloadDir = dir;
    }
  }

  getInfo() {
    return {
      droprId: this.droprId,
      deviceName: this.deviceName,
      fingerprintHex: this.fingerprintHex,
      port: this.listeningPort,
      localIp: findLocalLanIpv4(),
      downloadDir: this.downloadDir,
    };
  }

  getPairedPeers() {
    return this.pairedPeers.map((p) => ({ ...p }));
  }

  getHistory() {
    return this.history.map((h) => ({ ...h }));
  }

  loadPeers() {
    try {
      if (!fs.existsSync(this.peersPath)) return;
      const raw = JSON.parse(fs.readFileSync(this.peersPath, 'utf8'));
      if (Array.isArray(raw)) {
        this.pairedPeers = raw
          .filter((p) => p && typeof p.droprId === 'string' && typeof p.fingerprintSha256 === 'string')
          .map((p) => ({
            droprId: p.droprId,
            name: sanitizeName(p.name || p.droprId),
            fingerprintSha256: p.fingerprintSha256.toLowerCase(),
            lastHost: typeof p.lastHost === 'string' ? p.lastHost : '',
            lastPort: Number(p.lastPort) || 0,
            trust: ['trust', 'ask', 'block'].includes(p.trust) ? p.trust : p.autoAccept ? 'trust' : 'ask',
            notify: p.notify !== false,
            send: p.send !== false,
            lastSeenMs: Number(p.lastSeenMs) || Date.now(),
          }));
      }
    } catch {
      this.pairedPeers = [];
    }
  }

  savePeers() {
    try {
      fs.mkdirSync(this.configDir, { recursive: true });
      fs.writeFileSync(this.peersPath, JSON.stringify(this.pairedPeers, null, 2));
    } catch {}
  }

  loadHistory() {
    try {
      if (!fs.existsSync(this.historyPath)) return;
      const raw = JSON.parse(fs.readFileSync(this.historyPath, 'utf8'));
      if (Array.isArray(raw)) {
        this.history = raw.filter((h) => h && typeof h.id === 'string' && typeof h.filePath === 'string');
      }
    } catch {
      this.history = [];
    }
  }

  saveHistory() {
    try {
      fs.mkdirSync(this.configDir, { recursive: true });
      fs.writeFileSync(this.historyPath, JSON.stringify(this.history.slice(0, MAX_HISTORY_ITEMS), null, 2));
    } catch {}
  }

  _addHistoryEntry({ senderName, fileName, sizeBytes, filePath, via }) {
    const entry = {
      id: `${Date.now()}-${crypto.randomBytes(4).toString('hex')}`,
      senderName: sanitizeName(senderName),
      fileName: sanitizeFileName(fileName),
      sizeBytes: Number(sizeBytes) || 0,
      filePath,
      via: via || 'mTLS',
      receivedAt: Date.now(),
    };
    this.history.unshift(entry);
    if (this.history.length > MAX_HISTORY_ITEMS) this.history.length = MAX_HISTORY_ITEMS;
    this.saveHistory();
    if (this.listener.onHistoryChanged) this.listener.onHistoryChanged(this.getHistory());
    return entry;
  }

  removeHistoryEntry(id) {
    this.history = this.history.filter((h) => h.id !== id);
    this.saveHistory();
    if (this.listener.onHistoryChanged) this.listener.onHistoryChanged(this.getHistory());
  }

  clearHistory() {
    this.history = [];
    this.saveHistory();
    if (this.listener.onHistoryChanged) this.listener.onHistoryChanged(this.getHistory());
  }

  updatePeer(peerId, patch) {
    const idx = this.pairedPeers.findIndex((p) => p.droprId === peerId);
    if (idx < 0) return null;
    const prev = this.pairedPeers[idx];
    const next = { ...prev };
    if (typeof patch.name === 'string' && patch.name.trim()) next.name = sanitizeName(patch.name);
    if (['trust', 'ask', 'block'].includes(patch.trust)) next.trust = patch.trust;
    if (typeof patch.notify === 'boolean') next.notify = patch.notify;
    if (typeof patch.send === 'boolean') next.send = patch.send;
    if (typeof patch.lastHost === 'string') next.lastHost = patch.lastHost;
    if (typeof patch.lastPort === 'number' && patch.lastPort > 0) next.lastPort = patch.lastPort;
    if (typeof patch.lastSeenMs === 'number') next.lastSeenMs = patch.lastSeenMs;
    this.pairedPeers[idx] = next;
    this.savePeers();
    if (this.listener.onPeersChanged) this.listener.onPeersChanged(this.getPairedPeers());
    return { ...next };
  }

  updatePeerEndpoint(peerId, host, port) {
    if (!peerId || !host || !port || port <= 0) return;
    const peer = this.pairedPeers.find((p) => p.droprId === peerId);
    if (!peer) return;
    if (peer.lastHost !== host || peer.lastPort !== port) {
      this.updatePeer(peerId, { lastHost: host, lastPort: port, lastSeenMs: Date.now() });
    }
  }

  forgetPeer(peerId) {
    const before = this.pairedPeers.length;
    this.pairedPeers = this.pairedPeers.filter((p) => p.droprId !== peerId);
    if (this.pairedPeers.length !== before) {
      this.savePeers();
      if (this.listener.onPeersChanged) this.listener.onPeersChanged(this.getPairedPeers());
    }
  }

  _upsertPeer(peer) {
    const idx = this.pairedPeers.findIndex((p) => p.droprId === peer.droprId);
    if (idx >= 0) {
      const prev = this.pairedPeers[idx];
      this.pairedPeers[idx] = {
        ...prev,
        ...peer,
        trust: prev.trust,
        notify: prev.notify,
        send: prev.send,
      };
    } else {
      this.pairedPeers.push({
        droprId: peer.droprId,
        name: sanitizeName(peer.name),
        fingerprintSha256: peer.fingerprintSha256.toLowerCase(),
        lastHost: peer.lastHost || '',
        lastPort: peer.lastPort || 0,
        trust: 'ask',
        notify: true,
        send: true,
        lastSeenMs: Date.now(),
      });
    }
    this.savePeers();
    if (this.listener.onPeersChanged) this.listener.onPeersChanged(this.getPairedPeers());
  }

  _findPeerByFingerprint(fp) {
    return this.pairedPeers.find((p) => constantTimeEqualsHex(p.fingerprintSha256, fp)) || null;
  }

  createPairingTicket({ overrideHost = null } = {}) {
    const token = generateOneTimeToken();
    this.activePairingToken = token;
    this.activePairingExpiresAt = Date.now() + PAIR_TOKEN_TTL_MS;
    const host = overrideHost || findLocalLanIpv4();
    const port = this.listeningPort > 0 ? this.listeningPort : null;

    const params = new URLSearchParams();
    params.set('id', this.droprId);
    params.set('name', this.deviceName);
    params.set('tok', token);
    if (host) params.set('host', host);
    if (port) params.set('port', String(port));

    const shortDigits = String(parseInt(token.slice(0, 6), 16) % 1000000).padStart(6, '0');
    return {
      droprId: this.droprId,
      name: this.deviceName,
      token,
      displayCode: `${shortDigits.slice(0, 3)}-${shortDigits.slice(3, 6)}`,
      host,
      port,
      uri: `dropr://pair?${params.toString()}`,
      expiresAt: this.activePairingExpiresAt,
    };
  }

  async startServer({ bindHost = '0.0.0.0', port = 0 } = {}) {
    await this.stopServer();
    const server = tls.createServer(
      {
        key: this.identity.keyPem,
        cert: this.identity.certPem,
        minVersion: 'TLSv1.3',
        maxVersion: 'TLSv1.3',
        requestCert: true,
        rejectUnauthorized: false,
      },
      (socket) => {
        this._handleIncoming(socket).catch(() => {
          try { socket.destroy(); } catch {}
        });
      }
    );

    server.on('tlsClientError', () => {
      // klient přerušil handshake nebo nekompatibilní TLS
    });

    await new Promise((resolve, reject) => {
      server.once('error', reject);
      server.listen(port, bindHost, resolve);
    });

    const addr = server.address();
    this.server = server;
    this.listeningPort = typeof addr === 'object' && addr ? addr.port : -1;
    return this.listeningPort;
  }

  async stopServer() {
    this.cancelActiveTransfer();
    const srv = this.server;
    this.server = null;
    this.listeningPort = -1;
    if (!srv) return;
    await new Promise((resolve) => {
      try {
        srv.close(() => resolve());
      } catch {
        resolve();
      }
    });
  }

  isPaused() {
    return this.paused;
  }

  pauseTransfer() {
    if (this.paused) return true;
    this.paused = true;
    if (this.activeResponse && typeof this.activeResponse.pause === 'function') {
      try { this.activeResponse.pause(); } catch {}
    }
    if (this.lastProgress) {
      this._emitProgress({ ...this.lastProgress, paused: true, bytesPerSecond: 0 });
    }
    return true;
  }

  resumeTransfer() {
    if (!this.paused) return false;
    this.paused = false;
    if (this.activeResponse && typeof this.activeResponse.resume === 'function') {
      try { this.activeResponse.resume(); } catch {}
    }
    const resolvers = this._pauseResolvers.splice(0, this._pauseResolvers.length);
    for (const resolve of resolvers) resolve();
    if (this.lastProgress) {
      this._emitProgress({ ...this.lastProgress, paused: false });
    }
    return true;
  }

  _waitIfPaused() {
    if (!this.paused || this.cancelRequested) return Promise.resolve();
    return new Promise((resolve) => {
      this._pauseResolvers.push(resolve);
    });
  }

  cancelActiveTransfer() {
    this.cancelRequested = true;
    this.resumeTransfer();
    if (this.activeSocket) {
      try { this.activeSocket.destroy(); } catch {}
      this.activeSocket = null;
    }
    if (this.activeRequest) {
      try { this.activeRequest.destroy(); } catch {}
      this.activeRequest = null;
    }
    this.activeResponse = null;
  }

  _connectMtls(host, port, expectedFpHex = null) {
    return new Promise((resolve, reject) => {
      const sock = tls.connect(
        {
          host,
          port,
          key: this.identity.keyPem,
          cert: this.identity.certPem,
          minVersion: 'TLSv1.3',
          maxVersion: 'TLSv1.3',
          rejectUnauthorized: false,
          checkServerIdentity: () => undefined,
        },
        () => {
          try {
            const peerCert = sock.getPeerCertificate(false);
            if (!peerCert || !peerCert.raw) {
              sock.destroy();
              return reject(new Error('Chybí certifikát protistrany'));
            }
            const peerFp = sha256Hex(peerCert.raw);
            if (expectedFpHex && !constantTimeEqualsHex(peerFp, expectedFpHex)) {
              sock.destroy();
              return reject(new Error('Otisk certifikátu zařízení nesouhlasí'));
            }
            sock.setTimeout(SOCKET_TIMEOUT_MS);
            sock.on('timeout', () => sock.destroy(new Error('Vypršel čas spojení')));
            resolve({ socket: sock, peerCert, peerFp });
          } catch (err) {
            sock.destroy();
            reject(err);
          }
        }
      );
      sock.setTimeout(10000);
      sock.once('error', reject);
      sock.once('timeout', () => {
        sock.destroy();
        reject(new Error('Nepodařilo se připojit (vypršel čas)'));
      });
    });
  }

  async initiatePairing(host, port, token) {
    const cleanHost = String(host || '').trim();
    const cleanPort = Number(port);
    const cleanToken = String(token || '').trim();
    if (!cleanHost || !cleanPort || cleanPort < 1 || cleanPort > 65535 || !cleanToken) {
      throw new Error('Neplatné údaje pro párování.');
    }

    const { socket, peerCert, peerFp } = await this._connectMtls(cleanHost, cleanPort, null);
    this.activeSocket = socket;
    const reader = new DataStreamReader(socket);
    try {
      const peerPubDer = publicKeyDerFromCertRaw(peerCert.raw);

      writeUTF(socket, MSG_PAIR);
      writeUTF(socket, this.droprId);
      writeUTF(socket, this.deviceName);
      writeUTF(socket, cleanToken);

      const peerId = await reader.readUTF();
      const peerName = sanitizeName(await reader.readUTF());
      const sixCode = deriveSixDigitCode(this.identity.spkiDer, peerPubDer, cleanToken);

      const [approved, peerReply] = await Promise.all([
        this.listener.confirmPairing
          ? this.listener.confirmPairing({
              peerId,
              peerName,
              fingerprintHex: peerFp,
              sixDigitCode: sixCode,
              incoming: false,
            })
          : Promise.resolve(false),
        reader.readUTF(),
      ]);

      writeUTF(socket, approved ? MSG_ACCEPT : MSG_DECLINE);
      await new Promise((r) => setTimeout(r, 100));

      if (approved && peerReply === MSG_ACCEPT) {
        const peer = {
          droprId: peerId,
          name: peerName,
          fingerprintSha256: peerFp,
          lastHost: cleanHost,
          lastPort: cleanPort,
        };
        this._upsertPeer(peer);
        this._emitStatus(`Spárováno se zařízením ${peerName}.`);
        return { ok: true, peer: this.pairedPeers.find((p) => p.droprId === peerId) };
      }

      this._emitStatus('Párování bylo zamítnuto.');
      return { ok: false, reason: 'declined' };
    } finally {
      if (this.activeSocket === socket) this.activeSocket = null;
      try { socket.end(); } catch {}
    }
  }

  async sendFiles(peerId, filePaths, { overrideHost = null, overridePort = null } = {}) {
    const peer = this.pairedPeers.find((p) => p.droprId === peerId);
    if (!peer) throw new Error('Zařízení není spárováno.');
    if (peer.trust === 'block') throw new Error('Zařízení je zablokováno.');
    if (peer.send === false) throw new Error('Odesílání do tohoto zařízení je vypnuto.');

    const results = [];
    const queueTotal = filePaths.length;
    for (let i = 0; i < filePaths.length; i++) {
      const filePath = filePaths[i];
      if (this.cancelRequested && results.length > 0) break;
      const res = await this.sendFile(peer, filePath, {
        overrideHost,
        overridePort,
        queueIndex: i + 1,
        queueTotal,
      });
      results.push(res);
      if (!res.ok && res.cancelled) break;
    }
    return results;
  }

  async sendFile(peer, filePath, { overrideHost = null, overridePort = null, queueIndex = 1, queueTotal = 1 } = {}) {
    const host = overrideHost || peer.lastHost;
    const port = Number(overridePort || peer.lastPort);
    const fileName = sanitizeFileName(path.basename(filePath));

    if (!host || !port || port <= 0) {
      const msg = 'Zařízení není dostupné v lokální síti.';
      this._emitFinished({ ok: false, peerName: peer.name, fileName, message: msg, savedPath: null, incoming: false });
      return { ok: false, message: msg };
    }

    let stat;
    try {
      stat = fs.statSync(filePath);
      if (!stat.isFile()) throw new Error('Není to soubor');
    } catch {
      const msg = 'Soubor nelze přečíst.';
      this._emitFinished({ ok: false, peerName: peer.name, fileName, message: msg, savedPath: null, incoming: false });
      return { ok: false, message: msg };
    }

    this.cancelRequested = false;
    this.paused = false;
    const totalSize = stat.size;
    let socket = null;
    try {
      const sha256 = await sha256FileHex(filePath);
      const mimeType = guessMimeType(filePath);

      const conn = await this._connectMtls(host, port, peer.fingerprintSha256);
      socket = conn.socket;
      this.activeSocket = socket;
      const reader = new DataStreamReader(socket);

      writeUTF(socket, MSG_OFFER);
      writeUTF(socket, fileName);
      writeUTF(socket, mimeType);
      writeLong(socket, totalSize);
      writeUTF(socket, sha256);

      const response = await reader.readUTF();
      let resumeOffset = 0;
      if (response === MSG_ACCEPT) {
        resumeOffset = 0;
      } else if (response === MSG_ACCEPT_RESUME) {
        const offered = await reader.readLong();
        resumeOffset = Math.max(0, Math.min(totalSize, offered));
      } else {
        const msg = 'Příjemce přenos odmítl.';
        this._emitFinished({ ok: false, peerName: peer.name, fileName, message: msg, savedPath: null, incoming: false });
        return { ok: false, message: msg };
      }

      const remaining = Math.max(0, totalSize - resumeOffset);
      const resumed = resumeOffset > 0;
      const startMs = Date.now();
      let copied = 0;
      let lastProgressAt = 0;
      let windowStartMs = startMs;
      let windowBytes = 0;
      let instantBps = 0;

      if (remaining > 0) {
        const readStream = fs.createReadStream(filePath, {
          start: resumeOffset,
          end: totalSize - 1,
          highWaterMark: CHUNK_SIZE_BYTES,
        });
        for await (const chunk of readStream) {
          if (this.paused) {
            await this._waitIfPaused();
            windowStartMs = Date.now();
            windowBytes = 0;
          }
          if (this.cancelRequested) {
            readStream.destroy();
            break;
          }
          if (this.listener.applyThrottle) await this.listener.applyThrottle(chunk.length);
          await writeRawAsync(socket, chunk);
          copied += chunk.length;
          windowBytes += chunk.length;
          if (this.listener.onBytes) this.listener.onBytes('tx', chunk.length);
          const now = Date.now();
          if (now - lastProgressAt >= 80 || copied >= remaining) {
            const winElapsed = Math.max(1, now - windowStartMs);
            if (winElapsed >= 150 || copied >= remaining) {
              instantBps = Math.round((windowBytes * 1000) / winElapsed);
              windowStartMs = now;
              windowBytes = 0;
            }
            const avgBps = computeSpeed(copied, startMs);
            const displayBps = instantBps > 0 ? instantBps : avgBps;
            lastProgressAt = now;
            this._emitProgress({
              peerName: peer.name,
              fileName,
              transferredBytes: resumeOffset + copied,
              totalBytes: totalSize,
              bytesPerSecond: displayBps,
              avgBytesPerSecond: avgBps,
              etaSeconds: computeEtaSeconds(remaining - copied, displayBps),
              queueIndex,
              queueTotal,
              incoming: false,
              resumed,
            });
          }
        }
      }

      const durationMs = Math.max(1, Date.now() - startMs);
      const avgBytesPerSecond = computeSpeed(copied, startMs);

      if (this.cancelRequested) {
        const msg = 'Přenos zrušen.';
        this._emitFinished({ ok: false, cancelled: true, peerName: peer.name, fileName, sizeBytes: totalSize, durationMs, avgBytesPerSecond, message: msg, savedPath: null, incoming: false });
        return { ok: false, cancelled: true, message: msg };
      }

      const ack = await reader.readUTF();
      if (ack === MSG_DONE) {
        this.updatePeerEndpoint(peer.droprId, host, port);
        const msg = 'Odesláno a ověřeno (SHA-256).';
        this._emitFinished({ ok: true, peerName: peer.name, fileName, sizeBytes: totalSize, durationMs, avgBytesPerSecond, sha256, message: msg, savedPath: filePath, incoming: false });
        return { ok: true, message: msg };
      }

      const msg = 'Kontrolní součet nesedí.';
      this._emitFinished({ ok: false, peerName: peer.name, fileName, sizeBytes: totalSize, durationMs, avgBytesPerSecond, message: msg, savedPath: null, incoming: false });
      return { ok: false, message: msg };
    } catch (err) {
      const cancelled = this.cancelRequested;
      const msg = cancelled ? 'Přenos zrušen.' : `Chyba odesílání: ${err.message || err}`;
      this._emitFinished({ ok: false, cancelled, peerName: peer.name, fileName, message: msg, savedPath: null, incoming: false });
      return { ok: false, cancelled, message: msg };
    } finally {
      if (this.activeSocket === socket) this.activeSocket = null;
      if (socket) {
        try { socket.end(); } catch {}
      }
    }
  }

  async sendTextNote(peerId, text, opts = {}) {
    const content = String(text || '').trim();
    if (!content) throw new Error('Text zprávy je prázdný.');
    const stamp = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
    const tempFile = path.join(os.tmpdir(), `dropr-poznamka-${stamp}.txt`);
    fs.writeFileSync(tempFile, content, 'utf8');
    try {
      return await this.sendFiles(peerId, [tempFile], opts);
    } finally {
      fs.rm(tempFile, () => {});
    }
  }

  async sendToMultiplePeers(targets, filePaths) {
    const list = Array.isArray(targets) ? targets : [];
    const files = Array.isArray(filePaths) ? filePaths : [];
    if (list.length === 0 || files.length === 0) return [];
    const outcomes = [];
    this.cancelRequested = false;
    for (const target of list) {
      if (this.cancelRequested && outcomes.length > 0) break;
      const peerId = typeof target === 'string' ? target : target.peerId;
      const overrideHost = typeof target === 'object' ? target.overrideHost || null : null;
      const overridePort = typeof target === 'object' ? target.overridePort || null : null;
      try {
        const results = await this.sendFiles(peerId, files, { overrideHost, overridePort });
        const ok = results.every((r) => r.ok);
        outcomes.push({ peerId, ok, results });
        if (!ok && results.some((r) => r.cancelled)) break;
      } catch (err) {
        outcomes.push({ peerId, ok: false, error: err.message || String(err), results: [] });
      }
    }
    return outcomes;
  }

  async sendTextNoteToMultiplePeers(targets, text) {
    const content = String(text || '').trim();
    if (!content) throw new Error('Text zprávy je prázdný.');
    const stamp = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
    const tempFile = path.join(os.tmpdir(), `dropr-clip-${stamp}.txt`);
    fs.writeFileSync(tempFile, content, 'utf8');
    try {
      return await this.sendToMultiplePeers(targets, [tempFile]);
    } finally {
      fs.rm(tempFile, () => {});
    }
  }

  async downloadBrowserQrLink(rawUrl) {
    const target = String(rawUrl || '').trim();
    if (!/^https?:\/\/\S+/i.test(target)) {
      throw new Error('Neplatný HTTP odkaz.');
    }
    const dlUrl = target.endsWith('/download') ? target : `${target.replace(/\/+$/, '')}/download`;
    const parsed = new URL(dlUrl);
    const client = parsed.protocol === 'https:' ? https : http;

    this.cancelRequested = false;
    this.paused = false;
    fs.mkdirSync(this.downloadDir, { recursive: true });

    return new Promise((resolve) => {
      let tempPath = null;
      let finished = false;
      const finish = (result) => {
        if (finished) return;
        finished = true;
        this.activeRequest = null;
        this.activeResponse = null;
        resolve(result);
      };

      const req = client.get(
        parsed,
        { timeout: 30000 },
        (res) => {
          this.activeResponse = res;
          if (res.statusCode !== 200) {
            res.resume();
            const msg = `Odkaz vypršel nebo není dostupný (HTTP ${res.statusCode}).`;
            this._emitFinished({ ok: false, peerName: 'Browser QR', fileName: 'odkaz', message: msg, savedPath: null, incoming: true });
            return finish({ ok: false, message: msg });
          }

          const fileName = parseFilenameFromContentDisposition(res.headers['content-disposition']);
          const totalBytes = Number(res.headers['content-length'] || 0);
          tempPath = path.join(this.downloadDir, `.dropr-dl-${Date.now()}-${crypto.randomBytes(4).toString('hex')}.part`);
          const out = fs.createWriteStream(tempPath);
          const startMs = Date.now();
          let copied = 0;
          let lastProgressAt = 0;
          let windowStartMs = startMs;
          let windowBytes = 0;
          let instantBps = 0;

          res.on('data', (chunk) => {
            if (this.cancelRequested) {
              res.destroy();
              out.destroy();
              return;
            }
            copied += chunk.length;
            windowBytes += chunk.length;
            if (this.listener.onBytes) this.listener.onBytes('rx', chunk.length);
            const now = Date.now();
            if (now - lastProgressAt >= 80 || (totalBytes > 0 && copied >= totalBytes)) {
              const winElapsed = Math.max(1, now - windowStartMs);
              if (winElapsed >= 150 || (totalBytes > 0 && copied >= totalBytes)) {
                instantBps = Math.round((windowBytes * 1000) / winElapsed);
                windowStartMs = now;
                windowBytes = 0;
              }
              const avgBps = computeSpeed(copied, startMs);
              const displayBps = instantBps > 0 ? instantBps : avgBps;
              lastProgressAt = now;
              this._emitProgress({
                peerName: 'Browser QR',
                fileName,
                transferredBytes: copied,
                totalBytes: Math.max(totalBytes, copied),
                bytesPerSecond: displayBps,
                avgBytesPerSecond: avgBps,
                etaSeconds: totalBytes > 0 ? computeEtaSeconds(Math.max(0, totalBytes - copied), displayBps) : null,
                queueIndex: 1,
                queueTotal: 1,
                incoming: true,
                resumed: false,
              });
            }
          });

          out.on('finish', () => {
            const durationMs = Math.max(1, Date.now() - startMs);
            const avgBytesPerSecond = computeSpeed(copied, startMs);
            if (this.cancelRequested) {
              fs.rm(tempPath, () => {});
              const msg = 'Stahování zrušeno.';
              this._emitFinished({ ok: false, cancelled: true, peerName: 'Browser QR', fileName, sizeBytes: copied, durationMs, avgBytesPerSecond, message: msg, savedPath: null, incoming: true });
              return finish({ ok: false, cancelled: true, message: msg });
            }
            const dest = uniqueDestination(this.downloadDir, fileName);
            fs.renameSync(tempPath, dest);
            this._addHistoryEntry({
              senderName: 'Browser QR',
              fileName: path.basename(dest),
              sizeBytes: copied,
              filePath: dest,
              via: 'Browser QR',
            });
            const msg = `Uloženo: ${path.basename(dest)}`;
            this._emitFinished({ ok: true, peerName: 'Browser QR', fileName: path.basename(dest), sizeBytes: copied, durationMs, avgBytesPerSecond, message: msg, savedPath: dest, incoming: true });
            finish({ ok: true, savedPath: dest, message: msg });
          });

          out.on('error', (err) => {
            if (tempPath) fs.rm(tempPath, () => {});
            const msg = `Chyba ukládání: ${err.message}`;
            this._emitFinished({ ok: false, peerName: 'Browser QR', fileName, message: msg, savedPath: null, incoming: true });
            finish({ ok: false, message: msg });
          });

          res.on('error', (err) => {
            out.destroy();
            if (tempPath) fs.rm(tempPath, () => {});
            const msg = this.cancelRequested ? 'Stahování zrušeno.' : `Chyba stahování: ${err.message}`;
            this._emitFinished({ ok: false, cancelled: this.cancelRequested, peerName: 'Browser QR', fileName, message: msg, savedPath: null, incoming: true });
            finish({ ok: false, cancelled: this.cancelRequested, message: msg });
          });

          res.pipe(out);
        }
      );

      this.activeRequest = req;
      req.on('error', (err) => {
        if (tempPath) fs.rm(tempPath, () => {});
        const msg = this.cancelRequested ? 'Stahování zrušeno.' : `Chyba stahování: ${err.message}`;
        this._emitFinished({ ok: false, cancelled: this.cancelRequested, peerName: 'Browser QR', fileName: 'odkaz', message: msg, savedPath: null, incoming: true });
        finish({ ok: false, cancelled: this.cancelRequested, message: msg });
      });
    });
  }

  async _handleIncoming(socket) {
    socket.setTimeout(SOCKET_TIMEOUT_MS);
    socket.on('timeout', () => socket.destroy());
    this.activeSocket = socket;
    const reader = new DataStreamReader(socket);

    try {
      const peerCert = socket.getPeerCertificate(false);
      if (!peerCert || !peerCert.raw) return;
      const peerFp = sha256Hex(peerCert.raw);
      const rawAddr = socket.remoteAddress || '';
      const remoteIp = rawAddr.startsWith('::ffff:') ? rawAddr.slice(7) : rawAddr;

      const msgType = await reader.readUTF();
      if (msgType === MSG_PAIR) {
        await this._handleIncomingPair(socket, reader, peerFp, peerCert.raw, remoteIp);
      } else if (msgType === MSG_OFFER) {
        await this._handleIncomingOffer(socket, reader, peerFp, remoteIp);
      }
    } catch {
      // Nevalidní nebo přerušené spojení tiše uzavřeme
    } finally {
      if (this.activeSocket === socket) this.activeSocket = null;
      try { socket.end(); } catch {}
    }
  }

  async _handleIncomingPair(socket, reader, peerFp, peerCertRaw, remoteIp) {
    const peerId = await reader.readUTF();
    const peerName = sanitizeName(await reader.readUTF());
    const token = await reader.readUTF();

    // Pokud máme aktivní jednorázový token a nevypršel, porovnáme jej bezpečně.
    // Při ručním nebo opačném párování z telefonu s vlastním tokenem necháme rozhodnout uživatele přes 6místný SAS kód.
    const peerPubDer = publicKeyDerFromCertRaw(peerCertRaw);
    const sixCode = deriveSixDigitCode(this.identity.spkiDer, peerPubDer, token);

    writeUTF(socket, this.droprId);
    writeUTF(socket, this.deviceName);

    const tokenMatches =
      this.activePairingToken &&
      Date.now() < this.activePairingExpiresAt &&
      constantTimeEqualsHex(token, this.activePairingToken);

    const approved = this.listener.confirmPairing
      ? await this.listener.confirmPairing({
          peerId,
          peerName,
          fingerprintHex: peerFp,
          sixDigitCode: sixCode,
          incoming: true,
          tokenMatches: Boolean(tokenMatches),
        })
      : false;

    writeUTF(socket, approved ? MSG_ACCEPT : MSG_DECLINE);

    if (approved) {
      const peerAck = await reader.readUTF();
      if (peerAck === MSG_ACCEPT) {
        if (tokenMatches) {
          this.activePairingToken = null;
          this.activePairingExpiresAt = 0;
        }
        this._upsertPeer({
          droprId: peerId,
          name: peerName,
          fingerprintSha256: peerFp,
          lastHost: remoteIp,
          lastPort: 0,
        });
        this._emitStatus(`Spárováno se zařízením ${peerName}.`);
      }
    }
  }

  async _handleIncomingOffer(socket, reader, peerFp, remoteIp) {
    const peer = this._findPeerByFingerprint(peerFp);
    if (!peer || peer.trust === 'block') {
      writeUTF(socket, MSG_DECLINE);
      return;
    }

    const fileName = sanitizeFileName(await reader.readUTF());
    await reader.readUTF(); // mimeType
    const sizeBytes = await reader.readLong();
    const expectedSha = await reader.readUTF();

    if (sizeBytes < 0 || !Number.isFinite(sizeBytes)) {
      writeUTF(socket, MSG_DECLINE);
      return;
    }

    const accepted =
      peer.trust === 'trust'
        ? true
        : this.listener.confirmIncomingFile
          ? await this.listener.confirmIncomingFile({
              peerId: peer.droprId,
              senderName: peer.name,
              fileName,
              sizeBytes,
              notify: peer.notify !== false,
            })
          : false;

    if (!accepted) {
      writeUTF(socket, MSG_DECLINE);
      this._emitFinished({
        ok: false,
        peerName: peer.name,
        fileName,
        message: 'Příchozí přenos odmítnut.',
        savedPath: null,
        incoming: true,
      });
      return;
    }

    // Kontrola kolize názvu souboru podle nastavení (ask / rename / overwrite)
    fs.mkdirSync(this.downloadDir, { recursive: true });
    let destPath = path.join(this.downloadDir, fileName);
    if (fs.existsSync(destPath)) {
      const policy = this.listener.getOnExists ? this.listener.getOnExists() : 'rename';
      if (policy === 'ask' && this.listener.confirmOverwrite) {
        const decision = await this.listener.confirmOverwrite({ senderName: peer.name, fileName });
        if (decision === 'cancel') {
          writeUTF(socket, MSG_DECLINE);
          this._emitFinished({ ok: false, peerName: peer.name, fileName, message: 'Přenos přeskočen.', savedPath: null, incoming: true });
          return;
        }
        if (decision === 'rename') {
          destPath = uniqueDestination(this.downloadDir, fileName);
        }
      } else if (policy === 'rename') {
        destPath = uniqueDestination(this.downloadDir, fileName);
      }
    }

    this.cancelRequested = false;
    this.paused = false;
    const partPath = path.join(this.downloadDir, `.dropr-${safeShaPrefix(expectedSha)}.droprpart`);
    let existingSize = 0;
    try {
      if (fs.existsSync(partPath)) existingSize = fs.statSync(partPath).size;
    } catch {}

    let resumeOffset = safeResumeOffset(existingSize, sizeBytes);
    if (resumeOffset > 0) {
      try {
        fs.truncateSync(partPath, resumeOffset);
      } catch {
        fs.rm(partPath, () => {});
        resumeOffset = 0;
      }
    }

    if (resumeOffset > 0) {
      writeUTF(socket, MSG_ACCEPT_RESUME);
      writeLong(socket, resumeOffset);
    } else {
      writeUTF(socket, MSG_ACCEPT);
    }

    const remaining = Math.max(0, sizeBytes - resumeOffset);
    const resumed = resumeOffset > 0;
    const out = fs.createWriteStream(partPath, { flags: resumed ? 'a' : 'w' });
    const startMs = Date.now();
    let copied = 0;
    let lastProgressAt = 0;
    let windowStartMs = startMs;
    let windowBytes = 0;
    let instantBps = 0;

    try {
      while (copied < remaining && !this.cancelRequested) {
        if (this.paused) {
          await this._waitIfPaused();
          windowStartMs = Date.now();
          windowBytes = 0;
          if (this.cancelRequested) break;
        }
        const chunk = await reader.readSome(Math.min(CHUNK_SIZE_BYTES, remaining - copied));
        if (!chunk) break;
        if (this.listener.applyThrottle) await this.listener.applyThrottle(chunk.length);
        await new Promise((resolve, reject) => {
          out.write(chunk, (err) => (err ? reject(err) : resolve()));
        });
        copied += chunk.length;
        windowBytes += chunk.length;
        if (this.listener.onBytes) this.listener.onBytes('rx', chunk.length);
        const now = Date.now();
        if (now - lastProgressAt >= 80 || copied >= remaining) {
          const winElapsed = Math.max(1, now - windowStartMs);
          if (winElapsed >= 150 || copied >= remaining) {
            instantBps = Math.round((windowBytes * 1000) / winElapsed);
            windowStartMs = now;
            windowBytes = 0;
          }
          const avgBps = computeSpeed(copied, startMs);
          const displayBps = instantBps > 0 ? instantBps : avgBps;
          lastProgressAt = now;
          this._emitProgress({
            peerName: peer.name,
            fileName: path.basename(destPath),
            transferredBytes: resumeOffset + copied,
            totalBytes: sizeBytes,
            bytesPerSecond: displayBps,
            avgBytesPerSecond: avgBps,
            etaSeconds: computeEtaSeconds(remaining - copied, displayBps),
            queueIndex: 1,
            queueTotal: 1,
            incoming: true,
            resumed,
          });
        }
      }
      await new Promise((resolve) => out.end(resolve));
    } catch (err) {
      out.destroy();
      throw err;
    }

    const durationMs = Math.max(1, Date.now() - startMs);
    const avgBytesPerSecond = computeSpeed(copied, startMs);

    if (this.cancelRequested) {
      fs.rm(partPath, () => {});
      this._emitFinished({ ok: false, cancelled: true, peerName: peer.name, fileName, sizeBytes, durationMs, avgBytesPerSecond, message: 'Přenos zrušen.', savedPath: null, incoming: true });
      return;
    }

    const actualSha = await sha256FileHex(partPath);
    if (!constantTimeEqualsHex(actualSha, expectedSha)) {
      fs.rm(partPath, () => {});
      writeUTF(socket, MSG_FAIL);
      this._emitFinished({
        ok: false,
        peerName: peer.name,
        fileName,
        sizeBytes,
        durationMs,
        avgBytesPerSecond,
        message: 'Kontrolní součet nesedí. Dočasný soubor smazán.',
        savedPath: null,
        incoming: true,
      });
      return;
    }

    fs.renameSync(partPath, destPath);
    if (remoteIp && !peer.lastHost) {
      this.updatePeerEndpoint(peer.droprId, remoteIp, peer.lastPort);
    } else {
      this.updatePeer(peer.droprId, { lastSeenMs: Date.now() });
    }

    writeUTF(socket, MSG_DONE);
    const savedName = path.basename(destPath);
    this._addHistoryEntry({
      senderName: peer.name,
      fileName: savedName,
      sizeBytes,
      filePath: destPath,
      via: 'mTLS',
    });
    this._emitFinished({
      ok: true,
      peerName: peer.name,
      fileName: savedName,
      sizeBytes,
      durationMs,
      avgBytesPerSecond,
      sha256: actualSha,
      message: `Uloženo: ${savedName}`,
      savedPath: destPath,
      incoming: true,
      notify: peer.notify !== false,
    });
  }

  _emitProgress(progress) {
    const payload = { ...progress, paused: Boolean(progress.paused ?? this.paused) };
    this.lastProgress = payload;
    if (this.listener.onProgress) this.listener.onProgress(payload);
  }

  _emitFinished(info) {
    this.lastProgress = null;
    this.paused = false;
    if (this.listener.onTransferFinished) this.listener.onTransferFinished(info);
  }

  _emitStatus(msg) {
    if (this.listener.onStatus) this.listener.onStatus(msg);
  }
}

module.exports = {
  DroprProtocol,
  parsePairingUri,
  parseHotspotUri,
  parseAnyDroprLink,
  safeResumeOffset,
  uniqueDestination,
  sanitizeFileName,
  CHUNK_SIZE_BYTES,
};
