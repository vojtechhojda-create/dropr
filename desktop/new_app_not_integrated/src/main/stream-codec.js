'use strict';

// Přesný binární dekodér/enkodér pro Java DataInputStream / DataOutputStream
// (writeUTF/readUTF, writeLong/readLong, binární proud bloků).
class DataStreamReader {
  constructor(socket) {
    this.socket = socket;
    this.chunks = [];
    this.buffered = 0;
    this.ended = false;
    this.error = null;
    this.waiters = [];

    socket.on('data', (chunk) => {
      this.chunks.push(chunk);
      this.buffered += chunk.length;
      this._drainWaiters();
    });
    socket.on('end', () => {
      this.ended = true;
      this._drainWaiters();
    });
    socket.on('close', () => {
      this.ended = true;
      this._drainWaiters();
    });
    socket.on('error', (err) => {
      this.error = err;
      this.ended = true;
      this._drainWaiters();
    });
  }

  _drainWaiters() {
    while (this.waiters.length > 0) {
      const w = this.waiters[0];
      if (this.buffered >= w.needed) {
        this.waiters.shift();
        w.resolve(this._consume(w.needed));
      } else if (this.ended) {
        this.waiters.shift();
        w.reject(this.error || new Error('Spojení bylo předčasně ukončeno'));
      } else {
        break;
      }
    }
  }

  _consume(n) {
    if (n === 0) return Buffer.alloc(0);
    if (this.chunks[0].length >= n) {
      const first = this.chunks[0];
      if (first.length === n) {
        this.chunks.shift();
        this.buffered -= n;
        return first;
      }
      const out = first.subarray(0, n);
      this.chunks[0] = first.subarray(n);
      this.buffered -= n;
      return out;
    }
    const out = Buffer.allocUnsafe(n);
    let offset = 0;
    while (offset < n) {
      const head = this.chunks[0];
      const take = Math.min(head.length, n - offset);
      head.copy(out, offset, 0, take);
      offset += take;
      this.buffered -= take;
      if (take === head.length) {
        this.chunks.shift();
      } else {
        this.chunks[0] = head.subarray(take);
      }
    }
    return out;
  }

  readExact(n) {
    if (n === 0) return Promise.resolve(Buffer.alloc(0));
    if (this.buffered >= n) return Promise.resolve(this._consume(n));
    if (this.ended) return Promise.reject(this.error || new Error('Spojení bylo předčasně ukončeno'));
    return new Promise((resolve, reject) => {
      this.waiters.push({ needed: n, resolve, reject });
    });
  }

  async readSome(maxBytes) {
    if (this.buffered > 0) {
      return this._consume(Math.min(this.buffered, maxBytes));
    }
    if (this.ended) {
      if (this.error) throw this.error;
      return null;
    }
    await new Promise((resolve, reject) => {
      const onData = () => { cleanup(); resolve(); };
      const onEnd = () => { cleanup(); resolve(); };
      const onErr = (err) => { cleanup(); reject(err); };
      const cleanup = () => {
        this.socket.off('data', onData);
        this.socket.off('end', onEnd);
        this.socket.off('close', onEnd);
        this.socket.off('error', onErr);
      };
      this.socket.once('data', onData);
      this.socket.once('end', onEnd);
      this.socket.once('close', onEnd);
      this.socket.once('error', onErr);
    });
    if (this.buffered > 0) {
      return this._consume(Math.min(this.buffered, maxBytes));
    }
    return null;
  }

  async readUTF() {
    const lenBuf = await this.readExact(2);
    const len = lenBuf.readUInt16BE(0);
    const strBuf = await this.readExact(len);
    return decodeModifiedUtf8(strBuf);
  }

  async readLong() {
    const buf = await this.readExact(8);
    return Number(buf.readBigInt64BE(0));
  }
}

function encodeModifiedUtf8(str) {
  const bytes = [];
  for (let i = 0; i < str.length; i++) {
    const c = str.charCodeAt(i);
    if (c >= 0x0001 && c <= 0x007f) {
      bytes.push(c);
    } else if (c > 0x07ff) {
      bytes.push(0xe0 | ((c >> 12) & 0x0f));
      bytes.push(0x80 | ((c >> 6) & 0x3f));
      bytes.push(0x80 | (c & 0x3f));
    } else {
      bytes.push(0xc0 | ((c >> 6) & 0x1f));
      bytes.push(0x80 | (c & 0x3f));
    }
  }
  if (bytes.length > 65535) {
    throw new Error('UTF řetězec je příliš dlouhý');
  }
  return Buffer.from(bytes);
}

function decodeModifiedUtf8(buf) {
  let out = '';
  let i = 0;
  while (i < buf.length) {
    const b1 = buf[i++];
    if ((b1 & 0x80) === 0) {
      out += String.fromCharCode(b1);
    } else if ((b1 & 0xe0) === 0xc0 && i < buf.length) {
      const b2 = buf[i++];
      out += String.fromCharCode(((b1 & 0x1f) << 6) | (b2 & 0x3f));
    } else if ((b1 & 0xf0) === 0xe0 && i + 1 < buf.length) {
      const b2 = buf[i++];
      const b3 = buf[i++];
      out += String.fromCharCode(((b1 & 0x0f) << 12) | ((b2 & 0x3f) << 6) | (b3 & 0x3f));
    } else {
      out += '\ufffd';
    }
  }
  return out;
}

function writeUTF(socket, str) {
  const payload = encodeModifiedUtf8(String(str ?? ''));
  const len = Buffer.allocUnsafe(2);
  len.writeUInt16BE(payload.length, 0);
  socket.write(Buffer.concat([len, payload]));
}

function writeLong(socket, value) {
  const buf = Buffer.allocUnsafe(8);
  buf.writeBigInt64BE(BigInt(Math.trunc(value)), 0);
  socket.write(buf);
}

function writeRawAsync(socket, chunk) {
  return new Promise((resolve, reject) => {
    if (socket.destroyed) return reject(new Error('Spojení bylo ukončeno'));
    let settled = false;
    const cleanup = () => {
      socket.off('drain', onDrain);
      socket.off('error', onErr);
      socket.off('close', onClose);
    };
    const done = (err) => {
      if (settled) return;
      settled = true;
      cleanup();
      if (err) reject(err);
      else resolve();
    };
    const onDrain = () => done();
    const onErr = (err) => done(err);
    const onClose = () => done(new Error('Spojení bylo ukončeno'));

    const ok = socket.write(chunk, (err) => {
      if (err) done(err);
      else if (ok) done();
    });
    if (!ok) {
      socket.once('drain', onDrain);
      socket.once('error', onErr);
      socket.once('close', onClose);
    }
  });
}

module.exports = {
  DataStreamReader,
  encodeModifiedUtf8,
  decodeModifiedUtf8,
  writeUTF,
  writeLong,
  writeRawAsync,
};
