// N4.8a — compara a cadeia inteira do motor nativo (C++ no PC) com a referência web da N1.
// Antes: rodar os testes do motor no PC com --full (gravam os WAV do nativo e residuals.tsv em
// data/audio-reference/native/, fora do Git). Este script mede esses WAV com o mesmo medidor da N1.3
// e grava o resumo em reference/native-vs-web.json (vai para o Git):
//  - as 554 gravações com WAV na N1: diferença amostra a amostra e as medidas, durante a música. Quando a
//    fonte acaba, o Chrome joga fora o som que ainda estava dentro dos efeitos (o degrau mexe no pico
//    verdadeiro, nos harmônicos e no espectro); a cauda é conferida à parte, com as gravações do Chrome
//    com silêncio no fim (`paddedResidualDb`). No impulso, as medidas são do arquivo inteiro (a resposta
//    é a cauda, e lá dentro dos efeitos já não sobra nada no fim);
//  - as 612 misturas de 2 ambientes (só com o resumo na N1): pico, pico verdadeiro e RMS.
// Uso: npm run reference:native --workspace=@slowcore/audio-reference
import { readFileSync, writeFileSync, existsSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { decodeWavFloat32, nullTest, truePeak } from '../dist/index.js';
import { measureChannels, r3 } from './measure-lib.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const pkg = resolve(here, '..');
const root = resolve(pkg, '../..');
const nativeDir = join(root, 'data', 'audio-reference', 'native');
const web = JSON.parse(readFileSync(join(pkg, 'reference/web-full.json'), 'utf8'));
const core = JSON.parse(readFileSync(join(pkg, 'reference/web-core.json'), 'utf8'));
const webMeasures = JSON.parse(readFileSync(join(pkg, 'reference/web-measures.json'), 'utf8')).measures;
const isImpulse = (signal) => signal.startsWith('impulse');
const webviewWorst = JSON.parse(readFileSync(join(pkg, 'reference/webview-vs-web.json'), 'utf8')).worst;
const webDir = join(root, 'data', 'audio-reference', 'web', core.browser.replace(/[^\w.]+/g, '_'));
const residualsFile = join(nativeDir, 'residuals.tsv');
if (!existsSync(residualsFile)) {
  console.error(`Falta ${residualsFile}. Rode antes os testes do motor no PC com --full (ver packages/audio-reference/README.md).`);
  process.exit(1);
}

// residuals.tsv: key, residualDb, maxAbsDiff, tailResidualDb, musicEndFrame, firstTailDiffFrame
const cpp = {};
const padded = {};
for (const line of readFileSync(residualsFile, 'utf8').trim().split('\n').slice(1)) {
  const [key, residual, , tail, musicEnd] = line.split('\t');
  if (key.startsWith('padded/')) padded[key.slice(7)] = Number(residual);
  else cpp[key] = { residualDb: Number(residual), tailResidualDb: Number(tail), musicEnd: Number(musicEnd) };
}

const db = (x) => (x > 0 ? Math.round(2000 * Math.log10(x)) / 100 : -999);
const keys = Object.keys(web.renders).sort();
const result = {};
const started = Date.now();
let done = 0;
for (const key of keys) {
  const file = join(nativeDir, `${key}.wav`);
  if (!existsSync(file)) {
    console.error(`falta o WAV do nativo: ${key}`);
    process.exit(1);
  }
  const { channels } = decodeWavFloat32(readFileSync(file));
  const [l, r] = channels;
  let peak = 0, sumL = 0, sumR = 0, bad = 0;
  for (let i = 0; i < l.length; i++) {
    if (!Number.isFinite(l[i]) || !Number.isFinite(r[i])) { bad++; continue; }
    peak = Math.max(peak, Math.abs(l[i]), Math.abs(r[i]));
    sumL += l[i] * l[i];
    sumR += r[i] * r[i];
  }
  const w = web.renders[key];
  const rms = [db(Math.sqrt(sumL / l.length)), db(Math.sqrt(sumR / l.length))];
  const d = {
    sameLength: l.length === w.frames,
    invalidSamples: bad,
    samplePeakDb: r3(db(peak) - w.samplePeakDb),
    truePeakDb: r3(db(truePeak([l, r])) - w.truePeakDb),
    rmsDb: r3(Math.max(Math.abs(rms[0] - w.rmsDb[0]), Math.abs(rms[1] - w.rmsDb[1]))),
  };
  if (webMeasures[key]) {
    // durante a música, amostra a amostra (o mesmo nullTest da N1.4, só até o fim da música)
    const c = cpp[key];
    const refWav = decodeWavFloat32(readFileSync(join(webDir, `${key}.wav`)));
    const ref = refWav.channels;
    const cut = (ch) => ch.map((x) => x.subarray(0, c.musicEnd));
    const nt = nullTest(cut(ref), cut(channels));
    d.residualDb = r3(nt.residualDb);
    d.maxAbsDiff = Number(nt.maxAbsDiff.toExponential(3));
    d.peakResidualDb = r3(c.residualDb);
    if (padded[key] !== undefined) d.paddedResidualDb = r3(padded[key]);
    const signal = key.split('/')[2];
    const part = (ch) => (isImpulse(signal) ? ch : cut(ch));
    const ma = measureChannels(part(ref), refWav.sampleRate, signal);
    const mb = measureChannels(part(channels), refWav.sampleRate, signal);
    d.truePeakMusicDb = r3(mb.truePeakDb - ma.truePeakDb);
    if (ma.frequencyHz) d.cents = r3(1200 * Math.log2(mb.frequencyHz / ma.frequencyHz));
    if (ma.harmonicsDb) {
      const diffs = ma.harmonicsDb.map((v, i) => (v > -80 ? Math.abs(mb.harmonicsDb[i] - v) : 0));
      d.harmonicsDb = r3(Math.max(0, ...diffs));
    }
    if (ma.lufs !== undefined) d.lufs = r3(mb.lufs - ma.lufs);
    if (ma.thirdOctaveDb) {
      const top = Math.max(...ma.thirdOctaveDb.filter((v) => v !== null));
      const diffs = ma.thirdOctaveDb.map((v, i) => (v !== null && v > top - 60 ? Math.abs(mb.thirdOctaveDb[i] - v) : 0));
      d.thirdOctaveDb = r3(Math.max(...diffs));
    }
    if (ma.rt60?.t20 && mb.rt60?.t20) d.rt60Percent = r3((100 * (mb.rt60.t20 - ma.rt60.t20)) / ma.rt60.t20);
  }
  result[key] = d;
  if (++done % 100 === 0) console.log(`  ${done}/${keys.length} (${Math.round((Date.now() - started) / 1000)} s)`);
}

// pior caso de cada medida, no geral e por preset (o mais longe de 0; no resíduo, o mais alto)
const worst = (list, f) => list.reduce((acc, k) => {
  const v = f(result[k]);
  return v !== undefined && v !== null && Math.abs(v) > Math.abs(acc.value ?? 0) ? { value: v, key: k } : acc;
}, { value: 0, key: null });
const residualOf = (name) => (r) => (r[name] === undefined || r[name] === -999 ? undefined : 1000 + r[name]);
const fields = {
  samplePeakDb: (r) => r.samplePeakDb,
  truePeakDb: (r) => r.truePeakDb,
  truePeakMusicDb: (r) => r.truePeakMusicDb,
  rmsDb: (r) => r.rmsDb,
  maxAbsDiff: (r) => r.maxAbsDiff,
  residualDb: residualOf('residualDb'),
  peakResidualDb: residualOf('peakResidualDb'),
  paddedResidualDb: residualOf('paddedResidualDb'),
  cents: (r) => r.cents,
  harmonicsDb: (r) => r.harmonicsDb,
  lufs: (r) => r.lufs,
  thirdOctaveDb: (r) => r.thirdOctaveDb,
  rt60Percent: (r) => r.rt60Percent,
};
const isResidual = (name) => name.endsWith('ResidualDb') || name === 'residualDb';
const pick = (list, name) => {
  const w = worst(list, fields[name]);
  return isResidual(name) ? { value: w.key ? r3(w.value - 1000) : -999, key: w.key } : w;
};
const summary = {};
for (const name of Object.keys(fields)) summary[name] = pick(keys, name);
const groups = [...new Set(keys.map((k) => k.split('/')[1]))].sort();
const byPreset = {};
for (const g of groups) {
  const list = keys.filter((k) => k.split('/')[1] === g);
  byPreset[g] = Object.fromEntries(['truePeakDb', 'truePeakMusicDb', 'rmsDb', 'residualDb', 'cents', 'lufs', 'thirdOctaveDb', 'rt60Percent'].map((n) => [n, pick(list, n).value]));
}

writeFileSync(join(pkg, 'reference/native-vs-web.json'), JSON.stringify({
  description: 'N4.8a: a cadeia inteira do motor nativo (C++, no PC) contra a referência web da N1 (1166 gravações: 554 com WAV e as 612 misturas de 2 ambientes pelo resumo).',
  reference: core.browser,
  native: 'motor C++ do app nativo (apps/android/core/audio/src/main/cpp/engine), compilado no PC',
  allSameLength: keys.every((k) => result[k].sameLength),
  allValid: keys.every((k) => result[k].invalidSamples === 0),
  compared: keys.length,
  withWav: keys.filter((k) => webMeasures[k]).length,
  webviewVsWeb: { residualDb: webviewWorst.residualDb, truePeakDb: webviewWorst.truePeakDb, lufs: webviewWorst.lufs },
  worst: summary,
  byPreset,
  renders: result,
}, null, 1) + '\n');
console.log(`${keys.length} comparações em ${Math.round((Date.now() - started) / 1000)} s`);
console.table(summary);
