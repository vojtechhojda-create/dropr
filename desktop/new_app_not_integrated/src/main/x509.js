'use strict';

const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const BASE32 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';

function derLength(len) {
  if (len < 128) return Buffer.from([len]);
  const bytes = [];
  let n = len;
  while (n > 0) {
    bytes.unshift(n & 0xff);
    n >>>= 8;
  }
  return Buffer.from([0x80 | bytes.length, ...bytes]);
}

function wrapDer(tag, content) {
  return Buffer.concat([Buffer.from([tag]), derLength(content.length), content]);
}

function derSequence(...parts) {
  return wrapDer(0x30, Buffer.concat(parts));
}

function derSet(...parts) {
  return wrapDer(0x31, Buffer.concat(parts));
}

function derTagged(tagNum, content) {
  return wrapDer(0xa0 | tagNum, content);
}

function derIntegerFromBuffer(buf) {
  let start = 0;
  while (start < buf.length - 1 && buf[start] === 0 && (buf[start + 1] & 0x80) === 0) {
    start++;
  }
  let slice = buf.subarray(start);
  if (slice[0] & 0x80) {
    slice = Buffer.concat([Buffer.from([0x00]), slice]);
  }
  return wrapDer(0x02, slice);
}

function derIntegerSmall(val) {
  return derIntegerFromBuffer(Buffer.from([val & 0xff]));
}

function derBitString(content) {
  return wrapDer(0x03, Buffer.concat([Buffer.from([0x00]), content]));
}

function derUtf8(str) {
  return wrapDer(0x0c, Buffer.from(str, 'utf8'));
}

function derUtcTime(date) {
  const pad = (n) => String(n).padStart(2, '0');
  const yy = String(date.getUTCFullYear() % 100).padStart(2, '0');
  const s =
    yy +
    pad(date.getUTCMonth() + 1) +
    pad(date.getUTCDate()) +
    pad(date.getUTCHours()) +
    pad(date.getUTCMinutes()) +
    pad(date.getUTCSeconds()) +
    'Z';
  return wrapDer(0x17, Buffer.from(s, 'ascii'));
}

function derGeneralizedTime(date) {
  const pad = (n) => String(n).padStart(2, '0');
  const s =
    String(date.getUTCFullYear()).padStart(4, '0') +
    pad(date.getUTCMonth() + 1) +
    pad(date.getUTCDate()) +
    pad(date.getUTCHours()) +
    pad(date.getUTCMinutes()) +
    pad(date.getUTCSeconds()) +
    'Z';
  return wrapDer(0x18, Buffer.from(s, 'ascii'));
}

function derTime(date) {
  return date.getUTCFullYear() < 2050 ? derUtcTime(date) : derGeneralizedTime(date);
}

function derOid(arcs) {
  const out = [arcs[0] * 40 + arcs[1]];
  for (let i = 2; i < arcs.length; i++) {
    let v = arcs[i];
    const stack = [v & 0x7f];
    v >>>= 7;
    while (v > 0) {
      stack.push((v & 0x7f) | 0x80);
      v >>>= 7;
    }
    for (let j = stack.length - 1; j >= 0; j--) out.push(stack[j]);
  }
  return wrapDer(0x06, Buffer.from(out));
}

function derToPem(der, label) {
  const b64 = der.toString('base64').replace(/(.{64})/g, '$1\n');
  return `-----BEGIN ${label}-----\n${b64.replace(/\n$/, '')}\n-----END ${label}-----\n`;
}

function encodeBase32(buf) {
  let out = '';
  let acc = 0;
  let bits = 0;
  for (const byte of buf) {
    acc = (acc << 8) | byte;
    bits += 8;
    while (bits >= 5) {
      bits -= 5;
      out += BASE32[(acc >>> bits) & 0x1f];
    }
  }
  if (bits > 0) {
    out += BASE32[(acc << (5 - bits)) & 0x1f];
  }
  return out;
}

function sha256(buf) {
  return crypto.createHash('sha256').update(buf).digest();
}

function sha256Hex(buf) {
  return sha256(buf).toString('hex');
}

function formatIdFromPublicKey(spkiDer) {
  const b32 = encodeBase32(sha256(spkiDer)).slice(0, 16);
  return `${b32.slice(0, 4)}-${b32.slice(4, 8)}-${b32.slice(8, 12)}-${b32.slice(12, 16)}`;
}

function deriveSixDigitCode(pubA, pubB, token) {
  const bufA = Buffer.isBuffer(pubA) ? pubA : Buffer.from(pubA);
  const bufB = Buffer.isBuffer(pubB) ? pubB : Buffer.from(pubB);
  const cmp = Buffer.compare(bufA, bufB);
  const first = cmp <= 0 ? bufA : bufB;
  const second = cmp <= 0 ? bufB : bufA;
  const hash = crypto
    .createHash('sha256')
    .update(first)
    .update(Buffer.from([0x00]))
    .update(second)
    .update(Buffer.from([0x00]))
    .update(Buffer.from(String(token || ''), 'utf8'))
    .digest();
  const value =
    (((hash[0] & 0x7f) << 24) | ((hash[1] & 0xff) << 16) | ((hash[2] & 0xff) << 8) | (hash[3] & 0xff)) %
    1000000;
  return String(value).padStart(6, '0');
}

function constantTimeEqualsHex(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string') return false;
  const na = a.toLowerCase().replace(/:/g, '').trim();
  const nb = b.toLowerCase().replace(/:/g, '').trim();
  if (!na || !nb || na.length !== nb.length) return false;
  return crypto.timingSafeEqual(Buffer.from(na, 'ascii'), Buffer.from(nb, 'ascii'));
}

function buildSelfSignedCert(commonName) {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', {
    namedCurve: 'prime256v1',
  });
  const spkiDer = publicKey.export({ type: 'spki', format: 'der' });
  const keyPem = privateKey.export({ type: 'pkcs8', format: 'pem' });

  const now = Date.now();
  const notBefore = new Date(now - 60 * 1000);
  const notAfter = new Date(now + 3650 * 24 * 60 * 60 * 1000); // 10 let

  const serialRaw = crypto.randomBytes(8);
  serialRaw[0] &= 0x7f;
  if (serialRaw.every((b) => b === 0)) serialRaw[7] = 1;

  const ecdsaSha256 = derSequence(derOid([1, 2, 840, 10045, 4, 3, 2]));
  const version = derTagged(0, derIntegerSmall(2));
  const name = derSequence(derSet(derSequence(derOid([2, 5, 4, 3]), derUtf8(commonName))));
  const validity = derSequence(derTime(notBefore), derTime(notAfter));

  const tbs = derSequence(
    version,
    derIntegerFromBuffer(serialRaw),
    ecdsaSha256,
    name,
    validity,
    name,
    spkiDer
  );

  const signature = crypto.sign('sha256', tbs, privateKey);
  const certDer = derSequence(tbs, ecdsaSha256, derBitString(signature));
  const certPem = derToPem(certDer, 'CERTIFICATE');

  return {
    keyPem,
    certPem,
    certDer,
    spkiDer,
    droprId: formatIdFromPublicKey(spkiDer),
    fingerprintHex: sha256Hex(certDer),
  };
}

function loadOrCreateIdentity(configDir, commonName = 'Dropr-PC') {
  fs.mkdirSync(configDir, { recursive: true });
  const identityPath = path.join(configDir, 'identity.json');
  try {
    if (fs.existsSync(identityPath)) {
      const saved = JSON.parse(fs.readFileSync(identityPath, 'utf8'));
      if (saved && saved.keyPem && saved.certPem) {
        const x509 = new crypto.X509Certificate(saved.certPem);
        const expired = new Date(x509.validTo).getTime() < Date.now() + 24 * 60 * 60 * 1000;
        if (!expired) {
          const spkiDer = x509.publicKey.export({ type: 'spki', format: 'der' });
          const certDer = x509.raw;
          return {
            keyPem: saved.keyPem,
            certPem: saved.certPem,
            certDer,
            spkiDer,
            droprId: formatIdFromPublicKey(spkiDer),
            fingerprintHex: sha256Hex(certDer),
          };
        }
      }
    }
  } catch {
    // Pokud je soubor poškozený, vygenerujeme novou identitu
  }

  const identity = buildSelfSignedCert(commonName);
  fs.writeFileSync(
    identityPath,
    JSON.stringify({ keyPem: identity.keyPem, certPem: identity.certPem }, null, 2),
    { mode: 0o600 }
  );
  return identity;
}

function publicKeyDerFromCertRaw(certRaw) {
  const x509 = new crypto.X509Certificate(certRaw);
  return x509.publicKey.export({ type: 'spki', format: 'der' });
}

function generateOneTimeToken() {
  return crypto.randomBytes(16).toString('hex');
}

module.exports = {
  buildSelfSignedCert,
  loadOrCreateIdentity,
  formatIdFromPublicKey,
  deriveSixDigitCode,
  constantTimeEqualsHex,
  publicKeyDerFromCertRaw,
  generateOneTimeToken,
  sha256Hex,
  sha256,
};
