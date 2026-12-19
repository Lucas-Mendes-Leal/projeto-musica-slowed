// N4.10c — compara os WAV que o app nativo exporta no celular com os do app antigo.
// O arquivo do app antigo é refeito aqui: a gravação do `renderAudioOffline` no Chrome (N1) passada pelo mesmo
// `encodeWavFromChannels` da extensão. Como o app nativo ajusta o volume pelo pico verdadeiro (o antigo, pelo pico
// das amostras), o volume é igualado antes de subtrair um do outro.
// Uso: node packages/audio-reference/scripts/compare-export.mjs <pasta com os WAV do celular> [--write]
import { readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from 'esbuild';
import { decodeWavFloat32, truePeakDb } from '../dist/index.js';
import { r3 } from './measure-lib.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const pkg = resolve(here, '..');
const root = resolve(pkg, '../..');
const dir = process.argv[2];
if (!dir) {
  console.error('Falta a pasta com os WAV do celular (ver packages/audio-reference/README.md).');
  process.exit(1);
}
const bundle = await build({ entryPoints: [join(root, 'apps/extension/src/audio/wavEncoder.ts')], bundle: true, format: 'esm', write: false });
const { encodeWavFromChannels } = await import(`data:text/javascript;base64,${Buffer.from(bundle.outputFiles[0].text).toString('base64')}`);
const core = JSON.parse(readFileSync(join(pkg, 'reference/web-core.json'), 'utf8'));
const webDir = join(root, 'data', 'audio-reference', 'web', core.browser.replace(/[^\w.]+/g, '_'));
const tsv = readFileSync(join(pkg, 'reference/full-settings.tsv'), 'utf8').trim().split(/\r?\n/).map((l) => l.split('\t'));
const col = (name) => tsv[0].indexOf(name);
const rows = new Map(tsv.slice(1).map((r) => [r[col('key')], r]));

function readPcm16(b) {
  if (b.toString('latin1', 0, 4) !== 'RIFF' || b.readUInt16LE(20) !== 1 || b.readUInt16LE(34) !== 16) throw new Error('não é WAV de 16 bits');
  const ch = b.readUInt16LE(22);
  const n = b.readUInt32LE(40) / (2 * ch);
  if (b.length !== 44 + n * 2 * ch) throw new Error('o tamanho do arquivo não bate com o cabeçalho');
  const channels = Array.from({ length: ch }, () => new Float32Array(n));
  for (let i = 0; i < n; i++) for (let c = 0; c < ch; c++) channels[c][i] = b.readInt16LE(44 + (i * ch + c) * 2) / 32768;
  return { channels, sampleRate: b.readUInt32LE(24) };
}

const renders = {};
for (const name of readdirSync(dir).filter((f) => f.endsWith('.wav')).sort()) {
  const key = name.slice(0, -4).replaceAll('~', '/');
  const row = rows.get(key);
  const ours = readPcm16(readFileSync(join(dir, name)));
  const raw = decodeWavFloat32(readFileSync(join(webDir, `${key}.wav`)));
  const web = readPcm16(Buffer.from(encodeWavFromChannels(raw.channels, raw.sampleRate)));
  const [a, b] = [ours.channels, web.channels];
  // durante a música: no fim dela o Chrome joga fora o que ainda estava dentro dos efeitos
  const songFrames = Number(rows.get(`${row[col('rate')]}/normal/music`)[col('frames')]);
  const end = Math.min(b[0].length, Math.floor(songFrames / (Number(row[col('speed')]) * 2 ** (Number(row[col('cents')]) / 1200))) - 32);
  let xy = 0;
  let xx = 0;
  let yy = 0;
  for (const c of [0, 1]) for (let i = 0; i < end; i++) {
    xy += a[c][i] * b[c][i];
    xx += a[c][i] ** 2;
    yy += b[c][i] ** 2;
  }
  const gain = xy / xx;
  let err = 0;
  for (const c of [0, 1]) for (let i = 0; i < end; i++) err += (a[c][i] * gain - b[c][i]) ** 2;
  renders[key] = {
    sameLength: a[0].length === b[0].length && ours.sampleRate === web.sampleRate,
    residualDb: r3(10 * Math.log10(err / yy)),
    volumeDb: r3(-20 * Math.log10(gain)),
    truePeakDb: r3(truePeakDb(a)),
    oldTruePeakDb: r3(truePeakDb(b)),
  };
}
const list = Object.values(renders);
const range = (name) => [Math.min(...list.map((r) => r[name])), Math.max(...list.map((r) => r[name]))];
const summary = {
  files: list.length,
  allSameLength: list.every((r) => r.sameLength),
  residualDb: range('residualDb'),
  volumeDb: range('volumeDb'),
  truePeakDb: range('truePeakDb'),
  oldTruePeakDb: range('oldTruePeakDb'),
};
console.table(renders);
console.log(summary);
if (process.argv.includes('--write')) {
  writeFileSync(join(pkg, 'reference/export-vs-web.json'), JSON.stringify({
    description: 'N4.10c: os WAV exportados pelo app nativo no celular contra os do app antigo (renderAudioOffline + wavEncoder).',
    summary,
    renders,
  }, null, 1) + '\n');
}
