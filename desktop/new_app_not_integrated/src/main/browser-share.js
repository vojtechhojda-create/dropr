'use strict';

const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { findLocalLanIpv4 } = require('./mdns');

const EXPIRE_MS = 10 * 60 * 1000; // 10 minut

function escapeHtml(str) {
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function formatBytes(bytes) {
  if (bytes < 1024) return `${bytes} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${kb.toFixed(1)} KB`;
  const mb = kb / 1024;
  if (mb < 1024) return `${mb.toFixed(1)} MB`;
  return `${(mb / 1024).toFixed(2)} GB`;
}

function safeDownloadName(raw) {
  const base = path.basename(String(raw || 'soubor')).replace(/[\r\n"]/g, '_').trim();
  return base || 'soubor';
}

function buildLandingPage(fileName, sizeBytes, downloadPath) {
  const safeName = escapeHtml(fileName);
  const safePath = escapeHtml(downloadPath);
  return `<!DOCTYPE html>
<html lang="cs">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Dropr – ${safeName}</title>
<style>
  *{box-sizing:border-box;margin:0;padding:0}
  body{font-family:system-ui,-apple-system,Segoe UI,sans-serif;background:#0b100d;color:#e8f2ec;min-height:100vh;display:grid;place-items:center;padding:24px}
  .card{width:100%;max-width:400px;background:#151c18;border-radius:20px;padding:28px;text-align:center}
  h1{font-size:20px;font-weight:600;margin-bottom:6px;word-break:break-word}
  p{color:#8a9a90;font-size:14px;margin-bottom:22px}
  .btn{display:inline-block;width:100%;padding:14px 20px;border-radius:12px;background:#22e07a;color:#052e16;font-weight:600;text-decoration:none;font-size:15px}
  .note{margin-top:16px;font-size:12px;color:#8a9a90}
</style>
</head>
<body>
  <main class="card">
    <h1>${safeName}</h1>
    <p>${escapeHtml(formatBytes(sizeBytes))} · jednorázový odkaz</p>
    <a class="btn" href="${safePath}">Stáhnout soubor</a>
    <div class="note">Odesláno přes Dropr po lokální Wi-Fi (HTTP).</div>
  </main>
</body>
</html>`;
}

class BrowserShareServer {
  constructor({ onStateChange }) {
    this.onStateChange = onStateChange;
    this.server = null;
    this.expireTimer = null;
    this.session = null;
  }

  getState() {
    if (!this.session) return { active: false, status: 'idle' };
    return {
      active: this.session.status === 'ready' || this.session.status === 'downloading',
      status: this.session.status,
      fileName: this.session.fileName,
      sizeBytes: this.session.sizeBytes,
      url: this.session.url,
      expiresAt: this.session.expiresAt,
      progress: this.session.progress || 0,
    };
  }

  _emit() {
    if (typeof this.onStateChange === 'function') this.onStateChange(this.getState());
  }

  async start(filePath, { bindHost = '0.0.0.0', ttlMs = EXPIRE_MS } = {}) {
    await this.stop();
    const stat = fs.statSync(filePath);
    if (!stat.isFile()) throw new Error('Vybraná položka není soubor');

    const token = crypto.randomBytes(16).toString('hex');
    const fileName = safeDownloadName(filePath);
    const sizeBytes = stat.size;
    const basePath = `/${token}`;
    const downloadPath = `/${token}/download`;

    const server = http.createServer((req, res) => {
      if (!this.session || req.method !== 'GET') {
        res.writeHead(404);
        res.end('Not found');
        return;
      }
      const reqPath = (req.url || '/').split('?')[0];
      if (reqPath === basePath || reqPath === `${basePath}/`) {
        if (this.session.status !== 'ready') {
          res.writeHead(410, { 'Content-Type': 'text/plain; charset=utf-8' });
          res.end('Odkaz již byl použit nebo vypršel.');
          return;
        }
        const html = buildLandingPage(fileName, sizeBytes, downloadPath);
        res.writeHead(200, {
          'Content-Type': 'text/html; charset=utf-8',
          'Cache-Control': 'no-store',
        });
        res.end(html);
        return;
      }

      if (reqPath === downloadPath) {
        if (this.session.status !== 'ready') {
          res.writeHead(410, { 'Content-Type': 'text/plain; charset=utf-8' });
          res.end('Odkaz již byl použit nebo vypršel.');
          return;
        }
        this.session.status = 'downloading';
        this.session.progress = 0;
        this._emit();

        const encodedName = encodeURIComponent(fileName).replace(/'/g, '%27');
        res.writeHead(200, {
          'Content-Type': 'application/octet-stream',
          'Content-Length': String(sizeBytes),
          'Content-Disposition': `attachment; filename="${fileName.replace(/[^\x20-\x7e]/g, '_')}"; filename*=UTF-8''${encodedName}`,
          'Cache-Control': 'no-store',
        });

        let sent = 0;
        let finished = false;
        const stream = fs.createReadStream(filePath);
        stream.on('data', (chunk) => {
          sent += chunk.length;
          if (this.session && sizeBytes > 0) {
            this.session.progress = Math.min(1, sent / sizeBytes);
            this._emit();
          }
        });
        stream.on('end', () => {
          finished = true;
          if (this.session) {
            this.session.status = 'completed';
            this.session.progress = 1;
            this._emit();
          }
          setTimeout(() => this._closeServerOnly(), 500);
        });
        stream.on('error', () => {
          if (!res.headersSent) res.writeHead(500);
          res.end();
          if (this.session && !finished) {
            this.session.status = 'error';
            this._emit();
          }
        });
        res.on('close', () => {
          if (!finished) {
            stream.destroy();
            if (this.session && this.session.status === 'downloading') {
              this.session.status = 'ready';
              this.session.progress = 0;
              this._emit();
            }
          }
        });
        stream.pipe(res);
        return;
      }

      res.writeHead(404);
      res.end('Not found');
    });

    await new Promise((resolve, reject) => {
      server.once('error', reject);
      server.listen(0, bindHost, resolve);
    });

    const addr = server.address();
    const port = typeof addr === 'object' && addr ? addr.port : 0;
    const ip = bindHost === '127.0.0.1' ? '127.0.0.1' : findLocalLanIpv4();
    const url = `http://${ip}:${port}/${token}`;

    this.server = server;
    this.session = {
      status: 'ready',
      fileName,
      sizeBytes,
      url,
      token,
      port,
      expiresAt: Date.now() + ttlMs,
      progress: 0,
    };

    this.expireTimer = setTimeout(() => {
      if (this.session && (this.session.status === 'ready' || this.session.status === 'downloading')) {
        this.session.status = 'expired';
        this._emit();
      }
      this._closeServerOnly();
    }, ttlMs);
    if (this.expireTimer.unref) this.expireTimer.unref();

    this._emit();
    return this.getState();
  }

  _closeServerOnly() {
    if (this.expireTimer) {
      clearTimeout(this.expireTimer);
      this.expireTimer = null;
    }
    const srv = this.server;
    this.server = null;
    if (srv) {
      try { srv.close(); } catch {}
    }
  }

  async stop() {
    this._closeServerOnly();
    this.session = null;
    this._emit();
  }
}

module.exports = { BrowserShareServer };
