// N1.4 — compara a referência do WebView do celular com a do Chrome do PC, amostra a
// amostra e pelas medidas do medidor (N1.3). Grava reference/webview-vs-web.json (Git).
// Pela ADR 014, onde os dois diferem mais que um limite, aquele limite vira essa diferença
// (o celular é o piso do que dá para exigir do nativo).
// Uso: npm run reference:compare --workspace=@slowcore/audio-reference
import { readFileSync, writeFileSync, existsSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { decodeWavFloat32, nullTest } from '../dist/index.js';
import { measureWav, r3 } from './measure-lib.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const pkg = resolve(here, '..');
const root = resolve(pkg, '../..');
const pc = JSON.parse(readFileSync(join(pkg, 'reference/web-core.json'), 'utf8'));
const phone = JSON.parse(readFileSync(join(pkg, 'reference/webview-core.json'), 'utf8'));
const pcMeasures = JSON.parse(readFileSync(join(pkg, 'reference/web-measures.json'), 'utf8')).measures;
const wavDir = (b) => join(root, 'data', 'audio-reference', 'web', b.replace(/[^\w.]+/g, '_'));
const pcDir = wavDir(pc.browser);
const phoneDir = wavDir(phone.browser);
for (const d of [pcDir, phoneDir]) if (!existsSync(d)) { console.error(`faltam os WAV em ${d}`); process.exit(1); }

const keys = Object.keys(phone.renders).filter((k) => pc.renders[k]);
const result = {};
const started = Date.now();
for (const key of keys) {
  const signal = key.split('/')[2];
  const a = decodeWavFloat32(readFileSync(join(pcDir, `${key}.wav`))).channels;
  const bFile = join(phoneDir, `${key}.wav`);
  const b = decodeWavFloat32(readFileSync(bFile)).channels;
  const nt = nullTest(a, b);
  const ma = pcMeasures[key];
  const mb = measureWav(bFile, signal);
  const d = {
    sameLength: nt.referenceFrames === nt.testFrames,
    maxAbsDiff: Number(nt.maxAbsDiff.toExponential(3)),
    residualDb: r3(nt.residualDb),
    truePeakDb: r3(mb.truePeakDb - ma.truePeakDb),
  };
  if (ma.frequencyHz) d.cents = r3(1200 * Math.log2(mb.frequencyHz / ma.frequencyHz));
  if (ma.harmonicsDb) {
    // só harmônicos que existem de verdade (acima de -80 dB)
    const diffs = ma.harmonicsDb.map((v, i) => (v > -80 ? Math.abs(mb.harmonicsDb[i] - v) : 0));
    d.harmonicsDb = r3(Math.max(0, ...diffs));
  }
  if (ma.lufs !== undefined) d.lufs = r3(mb.lufs - ma.lufs);
  if (ma.thirdOctaveDb) {
    // bandas com som de verdade (até 60 dB abaixo da mais forte)
    const top = Math.max(...ma.thirdOctaveDb.filter((v) => v !== null));
    const diffs = ma.thirdOctaveDb.map((v, i) => (v !== null && v > top - 60 ? Math.abs(mb.thirdOctaveDb[i] - v) : 0));
    d.thirdOctaveDb = r3(Math.max(...diffs));
  }
  if (ma.rt60?.t20 && mb.rt60?.t20) d.rt60Percent = r3((100 * (mb.rt60.t20 - ma.rt60.t20)) / ma.rt60.t20);
  result[key] = d;
}

// resumo: pior caso de cada medida, no geral e por preset
const worst = (list, f) => list.reduce((w, k) => {
  const v = f(result[k]);
  return v !== undefined && v !== null && Math.abs(v) > Math.abs(w.value ?? 0) ? { value: v, key: k } : w;
}, { value: 0, key: null });
const fields = {
  maxAbsDiff: (r) => r.maxAbsDiff,
  // resíduo: o pior é o mais alto (mais perto de 0 dB); soma 1000 para virar "maior = pior"
  residualDb: (r) => (r.residualDb === -999 ? undefined : 1000 + r.residualDb),
  cents: (r) => r.cents,
  harmonicsDb: (r) => r.harmonicsDb,
  lufs: (r) => r.lufs,
  thirdOctaveDb: (r) => r.thirdOctaveDb,
  rt60Percent: (r) => r.rt60Percent,
  truePeakDb: (r) => r.truePeakDb,
};
const summary = {};
for (const [name, f] of Object.entries(fields)) {
  const w = worst(keys, f);
  summary[name] = name === 'residualDb' ? { value: w.key ? r3(w.value - 1000) : -999, key: w.key } : w;
}
const presets = [...new Set(keys.map((k) => k.split('/')[1]))].sort();
const byPreset = {};
for (const p of presets) {
  const list = keys.filter((k) => k.split('/')[1] === p);
  byPreset[p] = {
    maxAbsDiff: worst(list, fields.maxAbsDiff).value,
    residualDb: (() => { const w = worst(list, fields.residualDb); return w.key ? r3(w.value - 1000) : -999; })(),
    cents: worst(list, fields.cents).value,
    lufs: worst(list, fields.lufs).value,
    thirdOctaveDb: worst(list, fields.thirdOctaveDb).value,
    rt60Percent: worst(list, fields.rt60Percent).value,
  };
}
writeFileSync(join(pkg, 'reference/webview-vs-web.json'), JSON.stringify({
  description: 'N1.4: diferença entre o WebView do celular e o Chrome do PC rodando o mesmo motor web (referência core).',
  pc: pc.browser,
  phone: phone.browser,
  allSameLength: keys.every((k) => result[k].sameLength),
  compared: keys.length,
  worst: summary,
  byPreset,
  renders: result,
}, null, 1) + '\n');
console.log(`${keys.length} comparações em ${Math.round((Date.now() - started) / 1000)} s`);
console.table(summary);
console.table(byPreset);
