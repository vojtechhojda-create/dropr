'use strict';

const os = require('os');
const fs = require('fs');
const net = require('net');
const crypto = require('crypto');

const MAX_SAMPLES = 60;
const MAX_LOGS = 150;
const DEFAULT_BENCH_BYTES = 16 * 1024 * 1024; // 16 MB loopback test
const BENCH_CHUNK_BYTES = 64 * 1024;

function readLinuxNetDevBytes() {
  if (process.platform !== 'linux') return null;
  try {
    const raw = fs.readFileSync('/proc/net/dev', 'utf8');
    const lines = raw.split('\n').slice(2);
    let rx = 0;
    let tx = 0;
    for (const line of lines) {
      const idx = line.indexOf(':');
      if (idx < 0) continue;
      const iface = line.slice(0, idx).trim();
      if (!iface || iface === 'lo') continue;
      const cols = line.slice(idx + 1).trim().split(/\s+/);
      if (cols.length < 9) continue;
      rx += Number(cols[0]) || 0;
      tx += Number(cols[8]) || 0;
    }
    return { rx, tx };
  } catch {
    return null;
  }
}

function getNetworkInterfacesInfo() {
  const out = [];
  const raw = os.networkInterfaces();
  for (const [name, addrs] of Object.entries(raw)) {
    if (!addrs) continue;
    for (const a of addrs) {
      if (a.internal) continue;
      if (a.family !== 'IPv4' && a.family !== 'IPv6') continue;
      const lower = name.toLowerCase();
      const kind =
        lower.includes('wi-fi') || lower.includes('wifi') || lower.startsWith('wlan') || lower.startsWith('wl')
          ? 'Wi-Fi'
          : lower.includes('eth') || lower.startsWith('en')
            ? 'Ethernet'
            : lower.includes('tun') || lower.includes('tap') || lower.includes('wg')
              ? 'VPN'
              : 'Síť';
      out.push({
        name,
        kind,
        family: a.family,
        address: a.address,
        netmask: a.netmask || '',
        mac: a.mac && a.mac !== '00:00:00:00:00:00' ? a.mac.toUpperCase() : '–',
      });
    }
  }
  out.sort((a, b) => (a.family === 'IPv4' ? -1 : 1) - (b.family === 'IPv4' ? -1 : 1) || a.name.localeCompare(b.name));
  return out;
}

class TokenBucket {
  constructor(limitBps = 0) {
    this.limitBps = Math.max(0, Number(limitBps) || 0);
    this.tokens = this.limitBps;
    this.lastRefillMs = Date.now();
  }

  setLimit(limitBps) {
    this.limitBps = Math.max(0, Number(limitBps) || 0);
    this.tokens = this.limitBps;
    this.lastRefillMs = Date.now();
  }

  async consume(bytes) {
    if (this.limitBps <= 0 || bytes <= 0) return;
    while (true) {
      const now = Date.now();
      const elapsedSec = Math.max(0, (now - this.lastRefillMs) / 1000);
      this.lastRefillMs = now;
      this.tokens = Math.min(this.limitBps, this.tokens + elapsedSec * this.limitBps);
      if (this.tokens >= bytes) {
        this.tokens -= bytes;
        return;
      }
      const deficit = bytes - this.tokens;
      const waitMs = Math.max(5, Math.min(250, Math.ceil((deficit / this.limitBps) * 1000)));
      await new Promise((resolve) => setTimeout(resolve, waitMs));
    }
  }
}

class NetworkMonitor {
  constructor({ throttleLimitBps = 0, onTelemetry = null } = {}) {
    this.onTelemetry = onTelemetry;
    this.startedAt = Date.now();
    this.samples = [];
    this.logs = [];
    this.logSeq = 0;

    // Interval accumulators (reset every tick)
    this.bucketRx = 0;
    this.bucketTx = 0;
    this.lastTickMs = Date.now();
    this.prevSysCounters = readLinuxNetDevBytes();
    this.sysCountersAvailable = Boolean(this.prevSysCounters);

    // Session totals
    this.totalRxBytes = 0;
    this.totalTxBytes = 0;
    this.peakRxBps = 0;
    this.peakTxBps = 0;
    this.verifiedCount = 0;
    this.completedCount = 0;
    this.failedCount = 0;
    this.cancelledCount = 0;

    this.activeTransfer = null;
    this.lastBenchmark = null;
    this.peerProbes = new Map();
    this.recentTransfers = [];

    this.throttleBucket = new TokenBucket(throttleLimitBps);
    this.timer = null;

    this.recordLog('system', 'Monitor sítě a výkonu inicializován.');
  }

  start(intervalMs = 1000) {
    if (this.timer) return;
    this.lastTickMs = Date.now();
    this.prevSysCounters = readLinuxNetDevBytes();
    this.sysCountersAvailable = Boolean(this.prevSysCounters);
    this.timer = setInterval(() => {
      const snap = this.tick();
      if (typeof this.onTelemetry === 'function') this.onTelemetry(snap);
    }, intervalMs);
    if (this.timer.unref) this.timer.unref();
  }

  stop() {
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }

  getThrottleLimitBps() {
    return this.throttleBucket.limitBps;
  }

  setThrottleLimitBps(limitBps) {
    const clean = Math.max(0, Math.round(Number(limitBps) || 0));
    this.throttleBucket.setLimit(clean);
    const label = clean > 0 ? `${(clean / (1024 * 1024)).toFixed(0)} MB/s` : 'bez limitu';
    this.recordLog('system', `Limit přenosové rychlosti nastaven: ${label}.`);
    return clean;
  }

  async applyThrottle(bytes) {
    await this.throttleBucket.consume(bytes);
  }

  recordBytes(direction, bytes) {
    const n = Math.max(0, Number(bytes) || 0);
    if (n === 0) return;
    if (direction === 'rx') {
      this.bucketRx += n;
      this.totalRxBytes += n;
    } else {
      this.bucketTx += n;
      this.totalTxBytes += n;
    }
  }

  setActiveTransfer(progress) {
    this.activeTransfer = progress ? { ...progress, updatedAt: Date.now() } : null;
  }

  recordTransferFinished(info) {
    this.activeTransfer = null;
    const entry = {
      id: `${Date.now()}-${crypto.randomBytes(3).toString('hex')}`,
      ts: Date.now(),
      ok: Boolean(info.ok),
      cancelled: Boolean(info.cancelled),
      incoming: Boolean(info.incoming),
      peerName: String(info.peerName || '–'),
      fileName: String(info.fileName || '–'),
      sizeBytes: Number(info.sizeBytes) || 0,
      durationMs: Number(info.durationMs) || 0,
      avgBytesPerSecond: Number(info.avgBytesPerSecond) || 0,
      sha256: info.sha256 || '',
      message: String(info.message || ''),
    };
    this.recentTransfers.unshift(entry);
    if (this.recentTransfers.length > 25) this.recentTransfers.length = 25;

    if (info.ok) {
      this.completedCount++;
      if (info.sha256 || /SHA-256/i.test(entry.message)) this.verifiedCount++;
      const dirLabel = entry.incoming ? 'Přijato' : 'Odesláno';
      this.recordLog(
        'transfer',
        `${dirLabel}: ${entry.fileName} (${entry.peerName}) · ${(entry.avgBytesPerSecond / (1024 * 1024)).toFixed(1)} MB/s`
      );
    } else if (info.cancelled) {
      this.cancelledCount++;
      this.recordLog('transfer', `Přenos zrušen: ${entry.fileName} (${entry.peerName}).`);
    } else {
      this.failedCount++;
      this.recordLog('error', `Chyba přenosu: ${entry.fileName} – ${entry.message}`);
    }
  }

  recordLog(category, message) {
    const cleanCat = ['system', 'network', 'transfer', 'error'].includes(category) ? category : 'system';
    const entry = {
      id: ++this.logSeq,
      ts: Date.now(),
      category: cleanCat,
      message: String(message || '').slice(0, 320),
    };
    this.logs.unshift(entry);
    if (this.logs.length > MAX_LOGS) this.logs.length = MAX_LOGS;
    return entry;
  }

  clearStats() {
    this.samples = [];
    this.bucketRx = 0;
    this.bucketTx = 0;
    this.totalRxBytes = 0;
    this.totalTxBytes = 0;
    this.peakRxBps = 0;
    this.peakTxBps = 0;
    this.verifiedCount = 0;
    this.completedCount = 0;
    this.failedCount = 0;
    this.cancelledCount = 0;
    this.recentTransfers = [];
    this.lastTickMs = Date.now();
    this.recordLog('system', 'Statistiky relace byly vynulovány.');
  }

  tick() {
    const now = Date.now();
    const elapsedSec = Math.max(0.2, (now - this.lastTickMs) / 1000);
    this.lastTickMs = now;

    const rxBps = Math.round(this.bucketRx / elapsedSec);
    const txBps = Math.round(this.bucketTx / elapsedSec);
    this.bucketRx = 0;
    this.bucketTx = 0;

    if (rxBps > this.peakRxBps) this.peakRxBps = rxBps;
    if (txBps > this.peakTxBps) this.peakTxBps = txBps;

    let sysRxBps = null;
    let sysTxBps = null;
    const curSys = readLinuxNetDevBytes();
    if (curSys && this.prevSysCounters) {
      sysRxBps = Math.max(0, Math.round((curSys.rx - this.prevSysCounters.rx) / elapsedSec));
      sysTxBps = Math.max(0, Math.round((curSys.tx - this.prevSysCounters.tx) / elapsedSec));
    }
    this.prevSysCounters = curSys;
    this.sysCountersAvailable = Boolean(curSys);

    this.samples.push({ ts: now, rxBps, txBps, sysRxBps, sysTxBps });
    if (this.samples.length > MAX_SAMPLES) {
      this.samples.splice(0, this.samples.length - MAX_SAMPLES);
    }

    return this.getSnapshot();
  }

  async probePeer(host, port, timeoutMs = 2500) {
    const cleanHost = String(host || '').trim();
    const cleanPort = Number(port);
    if (!cleanHost || !cleanPort || cleanPort < 1 || cleanPort > 65535) {
      return { ok: false, host: cleanHost, port: cleanPort, rttMs: null, error: 'Neplatná adresa' };
    }
    const startNs = process.hrtime.bigint();
    const result = await new Promise((resolve) => {
      let settled = false;
      const done = (payload) => {
        if (settled) return;
        settled = true;
        resolve(payload);
      };
      const sock = net.createConnection({ host: cleanHost, port: cleanPort });
      sock.setTimeout(timeoutMs);
      sock.once('connect', () => {
        const rttMs = Number(process.hrtime.bigint() - startNs) / 1e6;
        sock.destroy();
        done({ ok: true, host: cleanHost, port: cleanPort, rttMs: Number(rttMs.toFixed(1)), checkedAt: Date.now() });
      });
      sock.once('timeout', () => {
        sock.destroy();
        done({ ok: false, host: cleanHost, port: cleanPort, rttMs: null, error: 'Timeout', checkedAt: Date.now() });
      });
      sock.once('error', (err) => {
        sock.destroy();
        done({
          ok: false,
          host: cleanHost,
          port: cleanPort,
          rttMs: null,
          error: err.code || err.message || 'Nedostupné',
          checkedAt: Date.now(),
        });
      });
    });

    const key = `${cleanHost}:${cleanPort}`;
    this.peerProbes.set(key, result);
    this.recordLog(
      result.ok ? 'network' : 'error',
      result.ok
        ? `Odezva ${cleanHost}:${cleanPort} – ${result.rttMs} ms`
        : `Zařízení ${cleanHost}:${cleanPort} nedostupné (${result.error})`
    );
    return result;
  }

  async runBenchmark({ payloadBytes = DEFAULT_BENCH_BYTES } = {}) {
    const targetBytes = Math.max(1024 * 1024, Math.min(64 * 1024 * 1024, Number(payloadBytes) || DEFAULT_BENCH_BYTES));
    this.recordLog('network', `Spouštím lokální TCP test propustnosti (${Math.round(targetBytes / (1024 * 1024))} MB)…`);

    const server = net.createServer((socket) => {
      socket.on('data', (chunk) => {
        // Echo single-byte pings for RTT measurement, drain payload chunks otherwise
        if (chunk.length === 1 && chunk[0] === 0x50) socket.write(Buffer.from([0x51]));
      });
      socket.on('error', () => {});
    });

    await new Promise((resolve, reject) => {
      server.once('error', reject);
      server.listen(0, '127.0.0.1', resolve);
    });
    const port = server.address().port;

    try {
      // 1. Measure RTT & jitter with 8 TCP ping probes
      const rtts = [];
      for (let i = 0; i < 8; i++) {
        const ms = await new Promise((resolve, reject) => {
          const t0 = process.hrtime.bigint();
          const s = net.createConnection({ host: '127.0.0.1', port }, () => {
            s.write(Buffer.from([0x50]));
          });
          s.once('data', () => {
            const elapsed = Number(process.hrtime.bigint() - t0) / 1e6;
            s.destroy();
            resolve(elapsed);
          });
          s.once('error', reject);
        });
        rtts.push(ms);
      }

      const avgRttMs = rtts.reduce((a, b) => a + b, 0) / rtts.length;
      let jitterSum = 0;
      for (let i = 1; i < rtts.length; i++) jitterSum += Math.abs(rtts[i] - rtts[i - 1]);
      const jitterMs = rtts.length > 1 ? jitterSum / (rtts.length - 1) : 0;

      // 2. Measure real loopback throughput
      const chunk = crypto.randomBytes(BENCH_CHUNK_BYTES);
      const tStart = process.hrtime.bigint();
      let sent = 0;
      await new Promise((resolve, reject) => {
        const s = net.createConnection({ host: '127.0.0.1', port }, () => {
          const push = () => {
            while (sent < targetBytes) {
              const len = Math.min(chunk.length, targetBytes - sent);
              const ok = s.write(len === chunk.length ? chunk : chunk.subarray(0, len));
              sent += len;
              if (!ok) {
                s.once('drain', push);
                return;
              }
            }
            s.end();
          };
          push();
        });
        s.once('finish', () => resolve());
        s.once('error', reject);
      });
      const elapsedSec = Math.max(0.001, Number(process.hrtime.bigint() - tStart) / 1e9);
      const bytesPerSecond = Math.round(sent / elapsedSec);
      const mbPerSec = bytesPerSecond / (1024 * 1024);

      this.lastBenchmark = {
        ts: Date.now(),
        payloadBytes: sent,
        durationMs: Math.round(elapsedSec * 1000),
        bytesPerSecond,
        mbPerSec: Number(mbPerSec.toFixed(1)),
        mbps: Number(((bytesPerSecond * 8) / 1e6).toFixed(1)),
        avgRttMs: Number(avgRttMs.toFixed(2)),
        jitterMs: Number(jitterMs.toFixed(2)),
        minRttMs: Number(Math.min(...rtts).toFixed(2)),
        maxRttMs: Number(Math.max(...rtts).toFixed(2)),
      };
      this.recordLog(
        'network',
        `Test hotov: ${this.lastBenchmark.mbPerSec} MB/s · RTT ${this.lastBenchmark.avgRttMs} ms · jitter ${this.lastBenchmark.jitterMs} ms`
      );
      return { ok: true, result: this.lastBenchmark };
    } finally {
      await new Promise((resolve) => server.close(() => resolve()));
    }
  }

  formatLogsCsv() {
    const header = 'cas,kategorie,zprava';
    const esc = (v) => `"${String(v).replace(/"/g, '""')}"`;
    const rows = this.logs
      .slice()
      .reverse()
      .map((l) => [new Date(l.ts).toISOString(), l.category, l.message].map(esc).join(','));
    return [header, ...rows].join('\n');
  }

  getSnapshot() {
    const last = this.samples.length > 0 ? this.samples[this.samples.length - 1] : { rxBps: 0, txBps: 0, sysRxBps: null, sysTxBps: null };
    const mem = process.memoryUsage();
    const totalMem = os.totalmem();
    const freeMem = os.freemem();

    return {
      ts: Date.now(),
      uptimeSec: Math.floor((Date.now() - this.startedAt) / 1000),
      currentRxBps: last.rxBps,
      currentTxBps: last.txBps,
      sysRxBps: last.sysRxBps,
      sysTxBps: last.sysTxBps,
      sysCountersAvailable: this.sysCountersAvailable,
      peakRxBps: this.peakRxBps,
      peakTxBps: this.peakTxBps,
      totalRxBytes: this.totalRxBytes,
      totalTxBytes: this.totalTxBytes,
      verifiedCount: this.verifiedCount,
      completedCount: this.completedCount,
      failedCount: this.failedCount,
      cancelledCount: this.cancelledCount,
      throttleLimitBps: this.throttleBucket.limitBps,
      activeTransfer: this.activeTransfer,
      samples: this.samples.slice(),
      recentTransfers: this.recentTransfers.slice(0, 12),
      interfaces: getNetworkInterfacesInfo(),
      lastBenchmark: this.lastBenchmark,
      peerProbes: Object.fromEntries(this.peerProbes.entries()),
      logs: this.logs.slice(0, 80),
      system: {
        platform: process.platform,
        arch: process.arch,
        hostname: os.hostname(),
        nodeVersion: process.version,
        rssBytes: mem.rss,
        heapUsedBytes: mem.heapUsed,
        osTotalMem: totalMem,
        osUsedMem: totalMem - freeMem,
      },
    };
  }
}

module.exports = {
  NetworkMonitor,
  TokenBucket,
  getNetworkInterfacesInfo,
  readLinuxNetDevBytes,
};
