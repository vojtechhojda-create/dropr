'use strict';

const dgram = require('dgram');
const os = require('os');

const MDNS_GROUP = '224.0.0.251';
const MDNS_PORT = 5353;
const SERVICE_TYPE = '_dropr._tcp.local.';

function findLocalLanIpv4() {
  const ifaces = os.networkInterfaces();
  let fallback = null;
  for (const [name, addrs] of Object.entries(ifaces)) {
    if (!addrs) continue;
    const lower = name.toLowerCase();
    const preferred =
      lower.includes('wi-fi') ||
      lower.includes('wifi') ||
      lower.startsWith('wlan') ||
      lower.startsWith('en') ||
      lower.startsWith('eth');
    for (const addr of addrs) {
      if (addr.family !== 'IPv4' || addr.internal) continue;
      if (preferred) return addr.address;
      if (!fallback) fallback = addr.address;
    }
  }
  return fallback || '127.0.0.1';
}

function getAllIpv4Interfaces() {
  const out = [];
  const ifaces = os.networkInterfaces();
  for (const addrs of Object.values(ifaces)) {
    if (!addrs) continue;
    for (const addr of addrs) {
      if (addr.family === 'IPv4' && !addr.internal) out.push(addr.address);
    }
  }
  return out;
}

function encodeName(fqdn) {
  const parts = [];
  for (const label of fqdn.split('.')) {
    if (!label) continue;
    const b = Buffer.from(label, 'utf8');
    const len = Math.min(63, b.length);
    parts.push(Buffer.from([len]), b.subarray(0, len));
  }
  parts.push(Buffer.from([0]));
  return Buffer.concat(parts);
}

function readName(buf, posObj) {
  const labels = [];
  let cur = posObj.pos;
  let jumped = false;
  let jumps = 0;
  while (cur < buf.length) {
    const b = buf[cur];
    if (b === 0) {
      if (!jumped) posObj.pos = cur + 1;
      return labels.length ? labels.join('.') + '.' : '';
    }
    if ((b & 0xc0) === 0xc0) {
      if (cur + 1 >= buf.length) return null;
      const ptr = ((b & 0x3f) << 8) | buf[cur + 1];
      if (!jumped) posObj.pos = cur + 2;
      jumped = true;
      cur = ptr;
      if (++jumps > 16) return null;
    } else {
      cur++;
      if (cur + b > buf.length) return null;
      labels.push(buf.subarray(cur, cur + b).toString('utf8'));
      cur += b;
    }
  }
  return null;
}

function parseTxt(buf, offset, len) {
  const attrs = {};
  let p = offset;
  const end = offset + len;
  while (p < end) {
    const entryLen = buf[p++];
    if (entryLen === 0 || p + entryLen > end) break;
    const kv = buf.subarray(p, p + entryLen).toString('utf8');
    p += entryLen;
    const eq = kv.indexOf('=');
    if (eq > 0) {
      attrs[kv.slice(0, eq)] = kv.slice(eq + 1);
    }
  }
  return attrs;
}

function encodeTxt(entries) {
  const parts = [];
  for (const entry of entries) {
    const b = Buffer.from(entry, 'utf8');
    const len = Math.min(255, b.length);
    parts.push(Buffer.from([len]), b.subarray(0, len));
  }
  return Buffer.concat(parts);
}

function buildPtrQuery(serviceType = SERVICE_TYPE) {
  const header = Buffer.alloc(12);
  header.writeUInt16BE(1, 4); // QDCOUNT = 1
  const qname = encodeName(serviceType);
  const tail = Buffer.alloc(4);
  tail.writeUInt16BE(12, 0); // QTYPE = PTR
  tail.writeUInt16BE(1, 2); // QCLASS = IN
  return Buffer.concat([header, qname, tail]);
}

function buildAnnouncement({ ip, port, droprId, name, roomCode }) {
  const instanceName = `dropr-${droprId}.${SERVICE_TYPE}`;
  const hostTarget = `dropr-${droprId.toLowerCase()}.local.`;

  const header = Buffer.alloc(12);
  header.writeUInt16BE(0x8400, 2); // authoritative response
  header.writeUInt16BE(4, 6); // ANCOUNT = 4

  const rrHead = (nameBuf, type, cls, ttl, rdata) => {
    const meta = Buffer.alloc(10);
    meta.writeUInt16BE(type, 0);
    meta.writeUInt16BE(cls, 2);
    meta.writeUInt32BE(ttl, 4);
    meta.writeUInt16BE(rdata.length, 8);
    return Buffer.concat([nameBuf, meta, rdata]);
  };

  const ptr = rrHead(encodeName(SERVICE_TYPE), 12, 1, 120, encodeName(instanceName));

  const targetBuf = encodeName(hostTarget);
  const srvHead = Buffer.alloc(6);
  srvHead.writeUInt16BE(0, 0);
  srvHead.writeUInt16BE(0, 2);
  srvHead.writeUInt16BE(port, 4);
  const srv = rrHead(encodeName(instanceName), 33, 0x8001, 120, Buffer.concat([srvHead, targetBuf]));

  const txtEntries = ['v=1', `id=${droprId}`, `name=${name}`, 'caps=resume,room,single'];
  if (roomCode && roomCode.length === 6) txtEntries.push(`room=${roomCode}`);
  const txt = rrHead(encodeName(instanceName), 16, 0x8001, 120, encodeTxt(txtEntries));

  const octets = ip.split('.').map((o) => Number(o) & 0xff);
  const aData = octets.length === 4 ? Buffer.from(octets) : Buffer.from([127, 0, 0, 1]);
  const aRec = rrHead(targetBuf, 1, 0x8001, 120, aData);

  return Buffer.concat([header, ptr, srv, txt, aRec]);
}

function parseMdnsPacket(buf, senderAddress, ownDroprId) {
  if (!buf || buf.length < 12) return { queriedForDropr: false, peers: [] };
  const flags = buf.readUInt16BE(2);
  const qdCount = buf.readUInt16BE(4);
  const anCount = buf.readUInt16BE(6);
  const nsCount = buf.readUInt16BE(8);
  const arCount = buf.readUInt16BE(10);

  const posObj = { pos: 12 };
  const isQuery = (flags & 0x8000) === 0;
  let queriedForDropr = false;

  for (let i = 0; i < qdCount; i++) {
    const qname = readName(buf, posObj);
    if (!qname || posObj.pos + 4 > buf.length) return { queriedForDropr, peers: [] };
    const qtype = buf.readUInt16BE(posObj.pos);
    posObj.pos += 4;
    if (isQuery && qname.toLowerCase() === SERVICE_TYPE && (qtype === 12 || qtype === 255)) {
      queriedForDropr = true;
    }
  }

  const totalRr = anCount + nsCount + arCount;
  if (totalRr === 0) return { queriedForDropr, peers: [] };

  const srvMap = new Map();
  const txtMap = new Map();
  const aMap = new Map();

  for (let i = 0; i < totalRr; i++) {
    const name = readName(buf, posObj);
    if (name === null || posObj.pos + 10 > buf.length) break;
    const type = buf.readUInt16BE(posObj.pos);
    const rdLen = buf.readUInt16BE(posObj.pos + 8);
    posObj.pos += 10;
    const rdataStart = posObj.pos;
    if (rdataStart + rdLen > buf.length) break;

    if (type === 33 && rdLen >= 6) {
      const port = buf.readUInt16BE(rdataStart + 4);
      const p = { pos: rdataStart + 6 };
      const target = readName(buf, p);
      if (target) {
        srvMap.set(name.toLowerCase(), { port, target: target.toLowerCase() });
      }
    } else if (type === 16) {
      txtMap.set(name.toLowerCase(), parseTxt(buf, rdataStart, rdLen));
    } else if (type === 1 && rdLen === 4) {
      const ip = `${buf[rdataStart]}.${buf[rdataStart + 1]}.${buf[rdataStart + 2]}.${buf[rdataStart + 3]}`;
      aMap.set(name.toLowerCase(), ip);
    }
    posObj.pos = rdataStart + rdLen;
  }

  const peers = [];
  for (const [svcKey, srv] of srvMap.entries()) {
    if (!svcKey.includes('._dropr._tcp.local')) continue;
    if (!srv.port || srv.port <= 0) continue;

    const attrs = txtMap.get(svcKey) || {};
    let id = attrs.id;
    if (!id) {
      const idx = svcKey.indexOf('._dropr._tcp');
      const raw = idx > 0 ? svcKey.slice(0, idx) : svcKey;
      id = (raw.startsWith('dropr-') ? raw.slice(6) : raw).toUpperCase();
    }
    if (ownDroprId && id.toUpperCase() === ownDroprId.toUpperCase()) continue;

    const host = aMap.get(srv.target) || senderAddress || '';
    if (!host) continue;

    const name = (attrs.name || id).trim().slice(0, 32) || id;
    let roomCode = null;
    if (attrs.room) {
      const clean = attrs.room.replace(/-/g, '').trim().toUpperCase();
      if (clean.length === 6) roomCode = clean;
    }

    peers.push({
      droprId: id,
      name,
      host,
      port: srv.port,
      roomCode,
      lastSeenMs: Date.now(),
    });
  }

  return { queriedForDropr, peers };
}

class DroprMdns {
  constructor({ droprId, deviceName, port, roomCode = null, onPeersChanged }) {
    this.droprId = droprId;
    this.deviceName = deviceName;
    this.port = port;
    this.roomCode = roomCode;
    this.onPeersChanged = onPeersChanged;
    this.peers = new Map();
    this.socket = null;
    this.timer = null;
    this.running = false;
  }

  setDeviceName(name) {
    this.deviceName = name;
    if (this.running) this.announceNow();
  }

  setPort(port) {
    this.port = port;
    if (this.running) this.announceNow();
  }

  setRoomCode(code) {
    const clean = typeof code === 'string' ? code.replace(/-/g, '').trim().toUpperCase() : '';
    this.roomCode = clean.length === 6 ? clean : null;
    if (this.running) {
      this.announceNow();
      this.queryNow();
    }
  }

  getPeers() {
    return Array.from(this.peers.values());
  }

  start() {
    if (this.running) return;
    this.running = true;
    try {
      const sock = dgram.createSocket({ type: 'udp4', reuseAddr: true });
      this.socket = sock;

      sock.on('error', () => {
        // V některých firemních sítích může být multicast blokován – aplikace funguje dál přes QR/IP
      });

      sock.on('message', (msg, rinfo) => {
        const parsed = parseMdnsPacket(msg, rinfo.address, this.droprId);
        if (parsed.queriedForDropr) this.announceNow();
        if (parsed.peers.length > 0) {
          let changed = false;
          for (const p of parsed.peers) {
            const prev = this.peers.get(p.droprId);
            this.peers.set(p.droprId, p);
            if (
              !prev ||
              prev.host !== p.host ||
              prev.port !== p.port ||
              prev.name !== p.name ||
              prev.roomCode !== p.roomCode
            ) {
              changed = true;
            }
          }
          if (changed) this._emit();
        }
      });

      sock.bind(MDNS_PORT, () => {
        if (!this.running || this.socket !== sock) return;
        try { sock.setMulticastTTL(255); } catch {}
        try { sock.setMulticastLoopback(false); } catch {}
        const ips = getAllIpv4Interfaces();
        if (ips.length === 0) {
          try { sock.addMembership(MDNS_GROUP); } catch {}
        } else {
          for (const ip of ips) {
            try { sock.addMembership(MDNS_GROUP, ip); } catch {}
          }
        }
        this.announceNow();
        this.queryNow();
      });

      this.timer = setInterval(() => {
        if (!this.running) return;
        this._pruneStale();
        this.announceNow();
        this.queryNow();
      }, 12000);
      if (this.timer.unref) this.timer.unref();
    } catch {
      // tiše ignorujeme, aplikace běží i bez mDNS
    }
  }

  stop() {
    this.running = false;
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
    const sock = this.socket;
    this.socket = null;
    if (sock) {
      try { sock.close(); } catch {}
    }
  }

  queryNow() {
    if (!this.socket) return;
    try {
      const pkt = buildPtrQuery(SERVICE_TYPE);
      this.socket.send(pkt, 0, pkt.length, MDNS_PORT, MDNS_GROUP, () => {});
    } catch {}
  }

  announceNow() {
    if (!this.socket || !this.port || this.port <= 0) return;
    const ip = findLocalLanIpv4();
    if (ip === '127.0.0.1') return;
    try {
      const pkt = buildAnnouncement({
        ip,
        port: this.port,
        droprId: this.droprId,
        name: this.deviceName,
        roomCode: this.roomCode,
      });
      this.socket.send(pkt, 0, pkt.length, MDNS_PORT, MDNS_GROUP, () => {});
    } catch {}
  }

  _pruneStale() {
    const cutoff = Date.now() - 90000;
    let changed = false;
    for (const [id, p] of this.peers.entries()) {
      if (p.lastSeenMs < cutoff) {
        this.peers.delete(id);
        changed = true;
      }
    }
    if (changed) this._emit();
  }

  _emit() {
    if (typeof this.onPeersChanged === 'function') {
      this.onPeersChanged(this.getPeers());
    }
  }
}

module.exports = {
  DroprMdns,
  findLocalLanIpv4,
  buildPtrQuery,
  buildAnnouncement,
  parseMdnsPacket,
  SERVICE_TYPE,
};
