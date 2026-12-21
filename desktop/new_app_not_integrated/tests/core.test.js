'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const http = require('node:http');
const crypto = require('node:crypto');

const {
  buildSelfSignedCert,
  loadOrCreateIdentity,
  formatIdFromPublicKey,
  deriveSixDigitCode,
  constantTimeEqualsHex,
} = require('../src/main/x509');
const { encodeQr, renderQrSvg } = require('../src/main/qr');
const { encodeModifiedUtf8, decodeModifiedUtf8 } = require('../src/main/stream-codec');
const { buildPtrQuery, buildAnnouncement, parseMdnsPacket } = require('../src/main/mdns');
const { BrowserShareServer } = require('../src/main/browser-share');
const { NetworkMonitor, TokenBucket } = require('../src/main/network-monitor');
const {
  DroprProtocol,
  parsePairingUri,
  parseHotspotUri,
  parseAnyDroprLink,
  safeResumeOffset,
  uniqueDestination,
  CHUNK_SIZE_BYTES,
} = require('../src/main/protocol');

function makeTempDir(prefix) {
  return fs.mkdtempSync(path.join(os.tmpdir(), prefix));
}

test('X.509 self-signed EC P-256 cert is valid and persistent', () => {
  const dir = makeTempDir('dropr-x509-');
  try {
    const id1 = loadOrCreateIdentity(dir, 'Dropr-Test');
    const x509 = new crypto.X509Certificate(id1.certPem);
    assert.ok(x509.subject.includes('CN=Dropr-Test'));
    assert.equal(x509.verify(x509.publicKey), true);
    assert.match(id1.droprId, /^[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}$/);
    assert.match(id1.fingerprintHex, /^[0-9a-f]{64}$/);

    const id2 = loadOrCreateIdentity(dir, 'Dropr-Test-2');
    assert.equal(id2.droprId, id1.droprId);
    assert.equal(id2.fingerprintHex, id1.fingerprintHex);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('deriveSixDigitCode is symmetric regardless of peer order', () => {
  const a = buildSelfSignedCert('A').spkiDer;
  const b = buildSelfSignedCert('B').spkiDer;
  const code1 = deriveSixDigitCode(a, b, 'deadbeef');
  const code2 = deriveSixDigitCode(b, a, 'deadbeef');
  assert.equal(code1, code2);
  assert.match(code1, /^\d{6}$/);
  assert.notEqual(code1, deriveSixDigitCode(a, b, 'cafebabe'));
});

test('Modified UTF-8 handles Czech diacritics roundtrip', () => {
  const sample = 'Příliš žluťoučký kůň úpěl ďábelské ódy – 123!';
  const encoded = encodeModifiedUtf8(sample);
  const decoded = decodeModifiedUtf8(encoded);
  assert.equal(decoded, sample);
});

test('QR code generator produces valid ISO/IEC 18004 matrix & SVG', () => {
  const payload = 'dropr://pair?id=ABCD-EFGH-IJKL-MNOP&name=Pixel+8&tok=0123456789abcdef&host=192.168.1.10&port=54321';
  const matrix = encodeQr(payload);
  assert.ok(matrix.length >= 21 && matrix.length <= 65);
  assert.equal(matrix.length, matrix[0].length);
  // Top-left finder corners must be dark
  assert.equal(matrix[0][0], true);
  assert.equal(matrix[0][6], true);
  assert.equal(matrix[6][0], true);
  assert.equal(matrix[3][3], true);
  assert.equal(matrix[1][1], false);

  const svg = renderQrSvg(payload);
  assert.ok(svg.startsWith('<svg '));
  assert.ok(svg.includes('<path d="'));
  assert.ok(svg.endsWith('</svg>'));
});

test('mDNS announcement and PTR query parse cleanly', () => {
  const query = buildPtrQuery();
  const parsedQ = parseMdnsPacket(query, '192.168.1.5', 'SELF-0000-0000-0000');
  assert.equal(parsedQ.queriedForDropr, true);
  assert.equal(parsedQ.peers.length, 0);

  const ann = buildAnnouncement({
    ip: '192.168.1.42',
    port: 49152,
    droprId: 'ABCD-1234-EFGH-5678',
    name: 'Můj telefon',
    roomCode: 'AB12CD',
  });
  const parsed = parseMdnsPacket(ann, '192.168.1.99', 'SELF-0000-0000-0000');
  assert.equal(parsed.peers.length, 1);
  assert.equal(parsed.peers[0].droprId, 'ABCD-1234-EFGH-5678');
  assert.equal(parsed.peers[0].name, 'Můj telefon');
  assert.equal(parsed.peers[0].host, '192.168.1.42');
  assert.equal(parsed.peers[0].port, 49152);
  assert.equal(parsed.peers[0].roomCode, 'AB12CD');

  // Self announcement is ignored
  const parsedSelf = parseMdnsPacket(ann, '192.168.1.99', 'ABCD-1234-EFGH-5678');
  assert.equal(parsedSelf.peers.length, 0);
});

test('URI parsers and resume offset helper', () => {
  const p = parsePairingUri('dropr://pair?id=ABCD-1234&name=Pixel+8&tok=abcdef&host=192.168.1.5&port=12345');
  assert.equal(p.droprId, 'ABCD-1234');
  assert.equal(p.name, 'Pixel 8');
  assert.equal(p.port, 12345);

  const hs = parseHotspotUri('dropr://hs?s=DROPR&p=secret&port=5555&fp=aabb&tok=1122');
  assert.equal(hs.ssid, 'DROPR');
  assert.equal(hs.port, 5555);

  assert.equal(parseAnyDroprLink('http://192.168.1.2:8080/abc').type, 'http');
  assert.equal(parseAnyDroprLink('invalid://foo'), null);

  assert.equal(safeResumeOffset(CHUNK_SIZE_BYTES + 1234, CHUNK_SIZE_BYTES * 3), CHUNK_SIZE_BYTES);
  assert.equal(safeResumeOffset(CHUNK_SIZE_BYTES * 3, CHUNK_SIZE_BYTES * 3), 0);
  assert.equal(constantTimeEqualsHex('aa:bb:cc', 'AABBCC'), true);
  assert.equal(constantTimeEqualsHex('aabbcc', 'aabbcd'), false);
});

test('uniqueDestination appends numeric suffix on collision', () => {
  const dir = makeTempDir('dropr-uniq-');
  try {
    const first = uniqueDestination(dir, 'fotka.jpg');
    fs.writeFileSync(first, '1');
    const second = uniqueDestination(dir, 'fotka.jpg');
    assert.equal(path.basename(second), 'fotka (1).jpg');
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('Full mTLS 1.3 pairing, file transfer, SHA-256 verification, and resume between two DroprProtocol instances', async () => {
  const root = makeTempDir('dropr-e2e-');
  const dirA = path.join(root, 'a');
  const dlA = path.join(root, 'dl-a');
  const dirB = path.join(root, 'b');
  const dlB = path.join(root, 'dl-b');
  const srcFile = path.join(root, 'test-payload.bin');

  // > 256 KB to exercise multi-chunk streaming + resume
  const payload = crypto.randomBytes(CHUNK_SIZE_BYTES * 2 + 17321);
  fs.writeFileSync(srcFile, payload);
  const expectedSha = crypto.createHash('sha256').update(payload).digest('hex');

  let finishedB = null;
  let sasA = null;
  let sasB = null;

  const nodeA = new DroprProtocol({
    configDir: dirA,
    downloadDir: dlA,
    deviceName: 'PC-A',
    listener: {
      confirmPairing: async (d) => { sasA = d.sixDigitCode; return true; },
      confirmIncomingFile: async () => true,
    },
  });
  const nodeB = new DroprProtocol({
    configDir: dirB,
    downloadDir: dlB,
    deviceName: 'PC-B',
    listener: {
      confirmPairing: async (d) => { sasB = d.sixDigitCode; return true; },
      confirmIncomingFile: async () => true,
      getOnExists: () => 'rename',
      onTransferFinished: (info) => { finishedB = info; },
    },
  });

  try {
    const portB = await nodeB.startServer({ bindHost: '127.0.0.1' });
    const ticketB = nodeB.createPairingTicket({ overrideHost: '127.0.0.1' });

    const pairRes = await nodeA.initiatePairing('127.0.0.1', portB, ticketB.token);
    assert.equal(pairRes.ok, true);
    assert.equal(sasA, sasB);
    assert.equal(nodeA.getPairedPeers().length, 1);
    assert.equal(nodeB.getPairedPeers().length, 1);

    // 1. Standard multi-chunk mTLS transfer
    const sendRes = await nodeA.sendFiles(nodeB.droprId, [srcFile], { overrideHost: '127.0.0.1', overridePort: portB });
    assert.equal(sendRes.length, 1);
    assert.equal(sendRes[0].ok, true);
    assert.ok(finishedB && finishedB.ok && finishedB.savedPath);
    const receivedBytes = fs.readFileSync(finishedB.savedPath);
    assert.equal(crypto.createHash('sha256').update(receivedBytes).digest('hex'), expectedSha);
    assert.equal(nodeB.getHistory().length, 1);

    // 2. Resume transfer from an existing .droprpart aligned to 256 KB
    const partPath = path.join(dlB, `.dropr-${expectedSha.slice(0, 16)}.droprpart`);
    fs.writeFileSync(partPath, payload.subarray(0, CHUNK_SIZE_BYTES + 500));
    let sawResumed = false;
    nodeA.listener.onProgress = (p) => { if (p.resumed) sawResumed = true; };
    const resumeRes = await nodeA.sendFiles(nodeB.droprId, [srcFile], { overrideHost: '127.0.0.1', overridePort: portB });
    assert.equal(resumeRes[0].ok, true);
    assert.equal(sawResumed, true);
    assert.equal(crypto.createHash('sha256').update(fs.readFileSync(finishedB.savedPath)).digest('hex'), expectedSha);
  } finally {
    await nodeA.stopServer();
    await nodeB.stopServer();
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test('BrowserShareServer serves file once and invalidates link afterwards', async () => {
  const dir = makeTempDir('dropr-http-');
  const filePath = path.join(dir, 'zprava.txt');
  fs.writeFileSync(filePath, 'Ahoj z Dropr!', 'utf8');

  const srv = new BrowserShareServer({ onStateChange: () => {} });
  try {
    const state = await srv.start(filePath, { bindHost: '127.0.0.1' });
    assert.equal(state.active, true);
    assert.ok(state.url.startsWith('http://127.0.0.1:'));

    const get = (url) =>
      new Promise((resolve, reject) => {
        http.get(url, (res) => {
          const chunks = [];
          res.on('data', (c) => chunks.push(c));
          res.on('end', () => resolve({ status: res.statusCode, body: Buffer.concat(chunks).toString('utf8') }));
        }).on('error', reject);
      });

    const page = await get(state.url);
    assert.equal(page.status, 200);
    assert.ok(page.body.includes('zprava.txt'));

    const dl1 = await get(`${state.url}/download`);
    assert.equal(dl1.status, 200);
    assert.equal(dl1.body, 'Ahoj z Dropr!');

    await new Promise((r) => setTimeout(r, 600));
    assert.equal(srv.getState().status, 'completed');
  } finally {
    await srv.stop();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('NetworkMonitor tracks throughput samples, peaks, logs, CSV export, and runs real TCP benchmark', async () => {
  const mon = new NetworkMonitor({ throttleLimitBps: 0 });
  mon.recordBytes('rx', 1024 * 1024);
  mon.recordBytes('tx', 512 * 1024);
  const snap1 = mon.tick();
  assert.equal(snap1.totalRxBytes, 1024 * 1024);
  assert.equal(snap1.totalTxBytes, 512 * 1024);
  assert.ok(snap1.peakRxBps > 0);
  assert.ok(snap1.samples.length === 1);

  mon.recordTransferFinished({
    ok: true,
    incoming: true,
    peerName: 'Pixel 8',
    fileName: 'video.mp4',
    sizeBytes: 1024 * 1024,
    durationMs: 250,
    avgBytesPerSecond: 4 * 1024 * 1024,
    sha256: 'abc123',
    message: 'Uloženo',
  });
  const snap2 = mon.getSnapshot();
  assert.equal(snap2.completedCount, 1);
  assert.equal(snap2.verifiedCount, 1);
  assert.ok(mon.formatLogsCsv().includes('video.mp4'));

  const bench = await mon.runBenchmark({ payloadBytes: 2 * 1024 * 1024 });
  assert.equal(bench.ok, true);
  assert.ok(bench.result.mbPerSec > 0);
  assert.ok(bench.result.avgRttMs >= 0);

  const probeFail = await mon.probePeer('127.0.0.1', 1, 200);
  assert.equal(probeFail.ok, false);

  mon.clearStats();
  assert.equal(mon.getSnapshot().totalRxBytes, 0);
  assert.equal(mon.getSnapshot().samples.length, 0);

  const bucket = new TokenBucket(1024 * 1024);
  await bucket.consume(1024);
});

test('DroprProtocol pause/resume gate and Send-to-All broadcast work reliably', async () => {
  const root = makeTempDir('dropr-bcast-');
  const dirA = path.join(root, 'a');
  const dirB = path.join(root, 'b');
  const dirC = path.join(root, 'c');
  const dlA = path.join(root, 'dl-a');
  const dlB = path.join(root, 'dl-b');
  const dlC = path.join(root, 'dl-c');
  const clipFile = path.join(root, 'dropr-clip-test.txt');
  fs.writeFileSync(clipFile, 'Ahoj všem zařízením!', 'utf8');

  const nodeA = new DroprProtocol({
    configDir: dirA,
    downloadDir: dlA,
    deviceName: 'Sender',
    listener: { confirmPairing: async () => true, confirmIncomingFile: async () => true },
  });
  const nodeB = new DroprProtocol({
    configDir: dirB,
    downloadDir: dlB,
    deviceName: 'Peer-B',
    listener: { confirmPairing: async () => true, confirmIncomingFile: async () => true, getOnExists: () => 'rename' },
  });
  const nodeC = new DroprProtocol({
    configDir: dirC,
    downloadDir: dlC,
    deviceName: 'Peer-C',
    listener: { confirmPairing: async () => true, confirmIncomingFile: async () => true, getOnExists: () => 'rename' },
  });

  try {
    // 1. Pause/Resume gate blocks and releases immediately
    let resumed = false;
    assert.equal(nodeA.pauseTransfer(), true);
    assert.equal(nodeA.isPaused(), true);
    const waitPromise = nodeA._waitIfPaused().then(() => { resumed = true; });
    await new Promise((r) => setTimeout(r, 30));
    assert.equal(resumed, false);
    assert.equal(nodeA.resumeTransfer(), true);
    await waitPromise;
    assert.equal(resumed, true);
    assert.equal(nodeA.isPaused(), false);

    // 2. Send-to-All delivers to both paired peers
    const portB = await nodeB.startServer({ bindHost: '127.0.0.1' });
    const portC = await nodeC.startServer({ bindHost: '127.0.0.1' });
    const ticketB = nodeB.createPairingTicket({ overrideHost: '127.0.0.1' });
    const ticketC = nodeC.createPairingTicket({ overrideHost: '127.0.0.1' });
    await nodeA.initiatePairing('127.0.0.1', portB, ticketB.token);
    await nodeA.initiatePairing('127.0.0.1', portC, ticketC.token);

    const outcomes = await nodeA.sendToMultiplePeers(
      [
        { peerId: nodeB.droprId, overrideHost: '127.0.0.1', overridePort: portB },
        { peerId: nodeC.droprId, overrideHost: '127.0.0.1', overridePort: portC },
      ],
      [clipFile]
    );
    assert.equal(outcomes.length, 2);
    assert.equal(outcomes.every((o) => o.ok), true);
    assert.equal(nodeB.getHistory().length, 1);
    assert.equal(nodeC.getHistory().length, 1);
  } finally {
    await nodeA.stopServer();
    await nodeB.stopServer();
    await nodeC.stopServer();
    fs.rmSync(root, { recursive: true, force: true });
  }
});
