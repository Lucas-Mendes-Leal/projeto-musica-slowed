import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { deflateSync } from 'node:zlib';

const SIZES = [16, 32, 48, 128];
const SUPERSAMPLE = 4;

const scriptDir = dirname(fileURLToPath(import.meta.url));
const outputDir = resolve(scriptDir, '../public/icons');

// Tabela CRC32 padrao IEEE 802.3 para chunks PNG
const CRC_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let n = 0; n < 256; n += 1) {
    let c = n;
    for (let k = 0; k < 8; k += 1) {
      c = (c & 1) !== 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
    table[n] = c >>> 0;
  }
  return table;
})();

function crc32(buffer) {
  let crc = 0xffffffff;
  for (let i = 0; i < buffer.length; i += 1) {
    crc = CRC_TABLE[(crc ^ buffer[i]) & 0xff] ^ (crc >>> 8);
  }
  return (crc ^ 0xffffffff) >>> 0;
}

function makeChunk(type, data) {
  const typeBytes = Buffer.from(type, 'ascii');
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);

  const crcInput = Buffer.concat([typeBytes, data]);
  const crcBuf = Buffer.alloc(4);
  crcBuf.writeUInt32BE(crc32(crcInput), 0);

  return Buffer.concat([len, typeBytes, data, crcBuf]);
}

function encodeRgbaPng(width, height, rgba) {
  const signature = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);

  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 6; // RGBA
  ihdr[10] = 0; // compression
  ihdr[11] = 0; // filter
  ihdr[12] = 0; // interlace

  const stride = width * 4;
  const raw = Buffer.alloc((stride + 1) * height);
  for (let y = 0; y < height; y += 1) {
    const rowStart = y * (stride + 1);
    raw[rowStart] = 0; // filter None
    rgba.copy(raw, rowStart + 1, y * stride, (y + 1) * stride);
  }

  const compressed = deflateSync(raw, { level: 9 });

  return Buffer.concat([
    signature,
    makeChunk('IHDR', ihdr),
    makeChunk('IDAT', compressed),
    makeChunk('IEND', Buffer.alloc(0)),
  ]);
}

function clamp01(value) {
  return Math.max(0, Math.min(1, value));
}

function lerp(a, b, t) {
  return a + (b - a) * t;
}

function mixColor(c1, c2, t) {
  const k = clamp01(t);
  return [lerp(c1[0], c2[0], k), lerp(c1[1], c2[1], k), lerp(c1[2], c2[2], k)];
}

function roundedBoxSdf(dx, dy, halfW, halfH, radius) {
  const qx = Math.abs(dx) - (halfW - radius);
  const qy = Math.abs(dy) - (halfH - radius);
  const outDist = Math.hypot(Math.max(qx, 0), Math.max(qy, 0));
  const inDist = Math.min(Math.max(qx, qy), 0);
  return outDist + inDist - radius;
}

function smoothCoverage(dist, aaWidth) {
  return clamp01(0.5 - dist / aaWidth);
}

const COLOR_BG = [14, 16, 22]; // #0E1016
const COLOR_GLOW = [30, 27, 75]; // #1E1B4B
const COLOR_BORDER = [38, 43, 58]; // #262B3A
const COLOR_VIOLET = [139, 92, 246]; // #8B5CF6
const COLOR_CYAN = [6, 182, 212]; // #06B6D4

const BARS = [
  { x: 0.22, halfH: 0.13 },
  { x: 0.36, halfH: 0.23 },
  { x: 0.50, halfH: 0.30 },
  { x: 0.64, halfH: 0.20 },
  { x: 0.78, halfH: 0.14 },
];

function sampleIconPixel(nx, ny, size) {
  const aa = 1 / (size * 1.4);
  const bgDist = roundedBoxSdf(nx - 0.5, ny - 0.5, 0.47, 0.47, 0.21);
  const bgAlpha = smoothCoverage(bgDist, aa);
  if (bgAlpha <= 0) {
    return [0, 0, 0, 0];
  }

  // Fundo escuro com brilho radial central suave
  const radial = Math.hypot(nx - 0.5, ny - 0.46) / 0.52;
  const glowMix = Math.pow(clamp01(1 - radial), 1.8) * 0.85;
  let rgb = mixColor(COLOR_BG, COLOR_GLOW, glowMix);

  // Borda sutil interna
  const borderWidth = size <= 24 ? 0.045 : 0.028;
  const innerDist = bgDist + borderWidth;
  if (innerDist > -aa) {
    const borderCoverage = smoothCoverage(-innerDist, aa) * 0.95;
    rgb = mixColor(rgb, COLOR_BORDER, 1 - borderCoverage);
  }

  // Barras arredondadas da onda sonora (violeta -> ciano)
  const barHalfW = size <= 20 ? 0.044 : 0.041;
  let barCoverage = 0;
  for (const bar of BARS) {
    const d = roundedBoxSdf(
      nx - bar.x,
      ny - 0.5,
      barHalfW,
      bar.halfH,
      barHalfW,
    );
    const cov = smoothCoverage(d, aa);
    if (cov > barCoverage) {
      barCoverage = cov;
    }
  }

  if (barCoverage > 0) {
    const gradientT = clamp01((nx - 0.2) / 0.6) * 0.75 + clamp01(1 - ny) * 0.25;
    const barColor = mixColor(COLOR_VIOLET, COLOR_CYAN, gradientT);
    rgb = mixColor(rgb, barColor, barCoverage);
  }

  return [rgb[0], rgb[1], rgb[2], bgAlpha * 255];
}

export function renderIcon(size) {
  const rgba = Buffer.alloc(size * size * 4);
  const sampleCount = SUPERSAMPLE * SUPERSAMPLE;

  for (let y = 0; y < size; y += 1) {
    for (let x = 0; x < size; x += 1) {
      let rSum = 0;
      let gSum = 0;
      let bSum = 0;
      let aSum = 0;

      for (let sy = 0; sy < SUPERSAMPLE; sy += 1) {
        for (let sx = 0; sx < SUPERSAMPLE; sx += 1) {
          const nx = (x + (sx + 0.5) / SUPERSAMPLE) / size;
          const ny = (y + (sy + 0.5) / SUPERSAMPLE) / size;
          const [r, g, b, a] = sampleIconPixel(nx, ny, size);
          const alphaNorm = a / 255;
          rSum += r * alphaNorm;
          gSum += g * alphaNorm;
          bSum += b * alphaNorm;
          aSum += a;
        }
      }

      const avgAlpha = aSum / sampleCount;
      const offset = (y * size + x) * 4;
      if (avgAlpha > 0.5) {
        const alphaWeight = aSum / 255;
        rgba[offset] = Math.round(clamp01(rSum / (alphaWeight * 255)) * 255);
        rgba[offset + 1] = Math.round(clamp01(gSum / (alphaWeight * 255)) * 255);
        rgba[offset + 2] = Math.round(clamp01(bSum / (alphaWeight * 255)) * 255);
        rgba[offset + 3] = Math.round(avgAlpha);
      } else {
        rgba[offset] = 0;
        rgba[offset + 1] = 0;
        rgba[offset + 2] = 0;
        rgba[offset + 3] = 0;
      }
    }
  }

  return encodeRgbaPng(size, size, rgba);
}

const isDirectCli =
  typeof process.argv[1] === 'string' &&
  resolve(process.argv[1]) === fileURLToPath(import.meta.url);

if (isDirectCli) {
  mkdirSync(outputDir, { recursive: true });
  for (const size of SIZES) {
    const pngBuffer = renderIcon(size);
    const filePath = resolve(outputDir, `icon-${size}.png`);
    writeFileSync(filePath, pngBuffer);
    console.log(`Gerado ${filePath} (${pngBuffer.length} bytes)`);
  }
}
