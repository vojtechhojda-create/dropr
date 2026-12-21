'use strict';

// Čistě JS generátor QR kódů ISO/IEC 18004 (Byte mode, EC Level M, verze 1–12).
// Přesný port desktop/QrCodeGenerator.java bez externích závislostí.

const GF_EXP = new Int32Array(512);
const GF_LOG = new Int32Array(256);

(() => {
  let x = 1;
  for (let i = 0; i < 255; i++) {
    GF_EXP[i] = x;
    GF_LOG[x] = i;
    x <<= 1;
    if ((x & 0x100) !== 0) x ^= 0x11d;
  }
  for (let i = 255; i < 512; i++) GF_EXP[i] = GF_EXP[i - 255];
})();

// {totalDataCw, ecCwPerBlock, g1Blocks, g1DataCw, g2Blocks, g2DataCw}
const VERSION_SPECS_M = [
  null,
  [16, 10, 1, 16, 0, 0],
  [28, 16, 1, 28, 0, 0],
  [44, 26, 1, 44, 0, 0],
  [64, 18, 2, 32, 0, 0],
  [86, 24, 2, 43, 0, 0],
  [108, 16, 4, 27, 0, 0],
  [124, 18, 4, 31, 0, 0],
  [154, 22, 2, 38, 2, 39],
  [182, 22, 3, 36, 2, 37],
  [216, 26, 4, 43, 1, 44],
  [254, 30, 1, 50, 4, 51],
  [290, 22, 6, 36, 2, 37],
];

const ALIGNMENT_POS = [
  null,
  [],
  [6, 18],
  [6, 22],
  [6, 26],
  [6, 30],
  [6, 34],
  [6, 22, 38],
  [6, 24, 42],
  [6, 26, 46],
  [6, 28, 50],
  [6, 30, 54],
  [6, 32, 58],
];

class BitBuffer {
  constructor() {
    this.bits = [];
  }
  append(val, len) {
    for (let i = len - 1; i >= 0; i--) {
      this.bits.push((val >>> i) & 1);
    }
  }
  get length() {
    return this.bits.length;
  }
  toBytes() {
    const out = new Uint8Array(Math.ceil(this.bits.length / 8));
    for (let i = 0; i < this.bits.length; i++) {
      if (this.bits[i]) out[i >>> 3] |= 1 << (7 - (i & 7));
    }
    return out;
  }
}

function gfMul(a, b) {
  if (a === 0 || b === 0) return 0;
  return GF_EXP[GF_LOG[a] + GF_LOG[b]];
}

function rsGenerator(degree) {
  const res = new Uint8Array(degree);
  res[degree - 1] = 1;
  let root = 1;
  for (let i = 0; i < degree; i++) {
    for (let j = 0; j < degree; j++) {
      res[j] = gfMul(res[j], root);
      if (j + 1 < degree) res[j] ^= res[j + 1];
    }
    root = gfMul(root, 2);
  }
  return res;
}

function rsComputeRemainder(data, degree) {
  const gen = rsGenerator(degree);
  const res = new Uint8Array(degree);
  for (let idx = 0; idx < data.length; idx++) {
    const factor = data[idx] ^ res[0];
    for (let i = 0; i < degree - 1; i++) res[i] = res[i + 1];
    res[degree - 1] = 0;
    if (factor !== 0) {
      for (let i = 0; i < degree; i++) res[i] ^= gfMul(gen[i], factor);
    }
  }
  return res;
}

function drawFinderPatterns(m, fn, size) {
  const origins = [
    [0, 0],
    [0, size - 7],
    [size - 7, 0],
  ];
  for (const [r0, c0] of origins) {
    for (let dr = -1; dr <= 7; dr++) {
      for (let dc = -1; dc <= 7; dc++) {
        const r = r0 + dr;
        const c = c0 + dc;
        if (r < 0 || r >= size || c < 0 || c >= size) continue;
        const dark =
          dr >= 0 &&
          dr <= 6 &&
          dc >= 0 &&
          dc <= 6 &&
          (dr === 0 || dr === 6 || dc === 0 || dc === 6 || (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4));
        m[r][c] = dark;
        fn[r][c] = true;
      }
    }
  }
}

function drawAlignmentPatterns(m, fn, version) {
  const pos = ALIGNMENT_POS[version];
  if (!pos.length) return;
  for (const r of pos) {
    for (const c of pos) {
      if (fn[r][c]) continue;
      for (let dr = -2; dr <= 2; dr++) {
        for (let dc = -2; dc <= 2; dc++) {
          m[r + dr][c + dc] = Math.max(Math.abs(dr), Math.abs(dc)) !== 1;
          fn[r + dr][c + dc] = true;
        }
      }
    }
  }
}

function drawTimingPatterns(m, fn, size) {
  for (let i = 8; i < size - 8; i++) {
    const dark = i % 2 === 0;
    if (!fn[6][i]) {
      m[6][i] = dark;
      fn[6][i] = true;
    }
    if (!fn[i][6]) {
      m[i][6] = dark;
      fn[i][6] = true;
    }
  }
}

function reserveFormatAndVersion(fn, size, version) {
  for (let i = 0; i <= 8; i++) {
    if (i !== 6) {
      fn[8][i] = true;
      fn[i][8] = true;
    }
  }
  for (let i = size - 8; i < size; i++) {
    fn[8][i] = true;
    fn[i][8] = true;
  }
  if (version >= 7) {
    for (let i = 0; i < 6; i++) {
      for (let j = 0; j < 3; j++) {
        fn[i][size - 11 + j] = true;
        fn[size - 11 + j][i] = true;
      }
    }
  }
}

function placeDataBits(m, fn, size, bytes) {
  let bitIdx = 0;
  const totalBits = bytes.length * 8;
  let upward = true;
  for (let right = size - 1; right >= 1; right -= 2) {
    if (right === 6) right = 5;
    for (let vert = 0; vert < size; vert++) {
      const r = upward ? size - 1 - vert : vert;
      for (let dx = 0; dx < 2; dx++) {
        const c = right - dx;
        if (!fn[r][c]) {
          let bit = false;
          if (bitIdx < totalBits) {
            bit = ((bytes[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) !== 0;
            bitIdx++;
          }
          m[r][c] = bit;
        }
      }
    }
    upward = !upward;
  }
}

function applyMask(m, fn, size, mask) {
  for (let r = 0; r < size; r++) {
    for (let c = 0; c < size; c++) {
      if (fn[r][c]) continue;
      let invert = false;
      switch (mask) {
        case 0: invert = (r + c) % 2 === 0; break;
        case 1: invert = r % 2 === 0; break;
        case 2: invert = c % 3 === 0; break;
        case 3: invert = (r + c) % 3 === 0; break;
        case 4: invert = (Math.floor(r / 2) + Math.floor(c / 3)) % 2 === 0; break;
        case 5: invert = ((r * c) % 2) + ((r * c) % 3) === 0; break;
        case 6: invert = (((r * c) % 2) + ((r * c) % 3)) % 2 === 0; break;
        case 7: invert = (((r + c) % 2) + ((r * c) % 3)) % 2 === 0; break;
      }
      if (invert) m[r][c] = !m[r][c];
    }
  }
}

function drawFormatBits(m, size, mask) {
  const data = mask; // EC Level M = 00
  let rem = data;
  for (let i = 0; i < 10; i++) rem = (rem << 1) ^ (((rem >>> 9) & 1) * 0x537);
  const bits = ((data << 10) | rem) ^ 0x5412;

  for (let i = 0; i <= 5; i++) m[8][i] = ((bits >>> i) & 1) !== 0;
  m[8][7] = ((bits >>> 6) & 1) !== 0;
  m[8][8] = ((bits >>> 7) & 1) !== 0;
  m[7][8] = ((bits >>> 8) & 1) !== 0;
  for (let i = 9; i < 15; i++) m[14 - i][8] = ((bits >>> i) & 1) !== 0;

  for (let i = 0; i < 7; i++) m[size - 1 - i][8] = ((bits >>> i) & 1) !== 0;
  for (let i = 7; i < 15; i++) m[8][size - 15 + i] = ((bits >>> i) & 1) !== 0;
}

function drawVersionBits(m, size, version) {
  let rem = version;
  for (let i = 0; i < 12; i++) rem = (rem << 1) ^ (((rem >>> 11) & 1) * 0x1f25);
  const bits = (version << 12) | rem;
  for (let i = 0; i < 18; i++) {
    const bit = ((bits >>> i) & 1) !== 0;
    const a = size - 11 + (i % 3);
    const b = Math.floor(i / 3);
    m[b][a] = bit;
    m[a][b] = bit;
  }
}

function matchesFinderLikeRow(m, r, c) {
  const p1 =
    m[r][c] && !m[r][c + 1] && m[r][c + 2] && m[r][c + 3] && m[r][c + 4] && !m[r][c + 5] && m[r][c + 6] &&
    !m[r][c + 7] && !m[r][c + 8] && !m[r][c + 9] && !m[r][c + 10];
  const p2 =
    !m[r][c] && !m[r][c + 1] && !m[r][c + 2] && !m[r][c + 3] &&
    m[r][c + 4] && !m[r][c + 5] && m[r][c + 6] && m[r][c + 7] && m[r][c + 8] && !m[r][c + 9] && m[r][c + 10];
  return p1 || p2;
}

function matchesFinderLikeCol(m, r, c) {
  const p1 =
    m[r][c] && !m[r + 1][c] && m[r + 2][c] && m[r + 3][c] && m[r + 4][c] && !m[r + 5][c] && m[r + 6][c] &&
    !m[r + 7][c] && !m[r + 8][c] && !m[r + 9][c] && !m[r + 10][c];
  const p2 =
    !m[r][c] && !m[r + 1][c] && !m[r + 2][c] && !m[r + 3][c] &&
    m[r + 4][c] && !m[r + 5][c] && m[r + 6][c] && m[r + 7][c] && m[r + 8][c] && !m[r + 9][c] && m[r + 10][c];
  return p1 || p2;
}

function computePenalty(m, size) {
  let penalty = 0;
  for (let r = 0; r < size; r++) {
    let run = 1;
    for (let c = 1; c < size; c++) {
      if (m[r][c] === m[r][c - 1]) {
        run++;
        if (run === 5) penalty += 3;
        else if (run > 5) penalty += 1;
      } else run = 1;
    }
  }
  for (let c = 0; c < size; c++) {
    let run = 1;
    for (let r = 1; r < size; r++) {
      if (m[r][c] === m[r - 1][c]) {
        run++;
        if (run === 5) penalty += 3;
        else if (run > 5) penalty += 1;
      } else run = 1;
    }
  }
  for (let r = 0; r < size - 1; r++) {
    for (let c = 0; c < size - 1; c++) {
      const v = m[r][c];
      if (v === m[r][c + 1] && v === m[r + 1][c] && v === m[r + 1][c + 1]) penalty += 3;
    }
  }
  for (let r = 0; r < size; r++) {
    for (let c = 0; c <= size - 11; c++) {
      if (matchesFinderLikeRow(m, r, c)) penalty += 40;
      if (matchesFinderLikeCol(m, c, r)) penalty += 40;
    }
  }
  let dark = 0;
  for (let r = 0; r < size; r++) for (let c = 0; c < size; c++) if (m[r][c]) dark++;
  const total = size * size;
  penalty += Math.floor(Math.abs(dark * 20 - total * 10) / total) * 10;
  return penalty;
}

function encodeQr(text) {
  const utf8 = Buffer.from(String(text || ''), 'utf8');
  let version = -1;
  for (let v = 1; v < VERSION_SPECS_M.length; v++) {
    const countBits = v <= 9 ? 8 : 16;
    const headerBits = 4 + countBits;
    if (headerBits + utf8.length * 8 <= VERSION_SPECS_M[v][0] * 8) {
      version = v;
      break;
    }
  }
  if (version < 0) {
    throw new Error(`Text je příliš dlouhý pro QR kód (${utf8.length} B)`);
  }

  const [totalDataCw, ecCwPerBlock, g1Blocks, g1DataCw, g2Blocks, g2DataCw] = VERSION_SPECS_M[version];
  const bits = new BitBuffer();
  bits.append(0b0100, 4);
  bits.append(utf8.length, version <= 9 ? 8 : 16);
  for (const b of utf8) bits.append(b, 8);

  const totalDataBits = totalDataCw * 8;
  bits.append(0, Math.min(4, totalDataBits - bits.length));
  while (bits.length % 8 !== 0) bits.append(0, 1);

  const dataCw = new Uint8Array(totalDataCw);
  const raw = bits.toBytes();
  dataCw.set(raw);
  let padToggle = true;
  for (let i = raw.length; i < totalDataCw; i++) {
    dataCw[i] = padToggle ? 0xec : 0x11;
    padToggle = !padToggle;
  }

  const totalBlocks = g1Blocks + g2Blocks;
  const dataBlocks = [];
  const ecBlocks = [];
  let offset = 0;
  for (let b = 0; b < totalBlocks; b++) {
    const len = b < g1Blocks ? g1DataCw : g2DataCw;
    const block = dataCw.subarray(offset, offset + len);
    dataBlocks.push(block);
    ecBlocks.push(rsComputeRemainder(block, ecCwPerBlock));
    offset += len;
  }

  const interleaved = [];
  const maxDataLen = Math.max(g1DataCw, g2DataCw);
  for (let i = 0; i < maxDataLen; i++) {
    for (let b = 0; b < totalBlocks; b++) {
      if (i < dataBlocks[b].length) interleaved.push(dataBlocks[b][i]);
    }
  }
  for (let i = 0; i < ecCwPerBlock; i++) {
    for (let b = 0; b < totalBlocks; b++) interleaved.push(ecBlocks[b][i]);
  }

  const size = version * 4 + 17;
  const modules = Array.from({ length: size }, () => Array(size).fill(false));
  const isFn = Array.from({ length: size }, () => Array(size).fill(false));

  drawFinderPatterns(modules, isFn, size);
  drawAlignmentPatterns(modules, isFn, version);
  drawTimingPatterns(modules, isFn, size);
  modules[size - 8][8] = true;
  isFn[size - 8][8] = true;
  reserveFormatAndVersion(isFn, size, version);
  placeDataBits(modules, isFn, size, interleaved);

  let bestPenalty = Infinity;
  let best = modules;
  for (let mask = 0; mask < 8; mask++) {
    const candidate = modules.map((row) => row.slice());
    applyMask(candidate, isFn, size, mask);
    drawFormatBits(candidate, size, mask);
    if (version >= 7) drawVersionBits(candidate, size, version);
    const p = computePenalty(candidate, size);
    if (p < bestPenalty) {
      bestPenalty = p;
      best = candidate;
    }
  }
  return best;
}

function renderQrSvg(text, { fg = '#060a08', bg = '#ffffff', quiet = 3 } = {}) {
  const matrix = encodeQr(text);
  const n = matrix.length;
  const total = n + quiet * 2;
  let pathD = '';
  for (let y = 0; y < n; y++) {
    for (let x = 0; x < n; x++) {
      if (matrix[y][x]) {
        pathD += `M${x + quiet} ${y + quiet}h1v1h-1z`;
      }
    }
  }
  return (
    `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${total} ${total}" shape-rendering="crispEdges" role="img" aria-label="QR kód">` +
    `<rect width="${total}" height="${total}" fill="${bg}"/>` +
    `<path d="${pathD}" fill="${fg}"/>` +
    `</svg>`
  );
}

module.exports = { encodeQr, renderQrSvg };
