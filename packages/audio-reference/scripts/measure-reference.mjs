// N1.3 — mede os WAV da referência web (gerados por `npm run reference:web`) com o medidor
// compartilhado e grava reference/web-measures.json (vai para o Git). É esse arquivo que o
// motor nativo vai ter que repetir dentro dos limites da ADR 014.
// Uso: npm run reference:measure --workspace=@slowcore/audio-reference
import { readFileSync, readdirSync, statSync, writeFileSync, existsSync } from 'node:fs';
import { dirname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  decodeWavFloat32, dominantFrequency, harmonics, integratedLoudness, reverbTime,
  soundEndSeconds, thirdOctaveBandsDb, truePeakDb,
} from '../dist/index.js';

const here = dirname(fileURLToPath(import.meta.url));
const pkg = resolve(here, '..');
const root = resolve(pkg, '../..');
const core = JSON.parse(readFileSync(join(pkg, 'reference/web-core.json'), 'utf8'));
const dir = join(root, 'data', 'audio-reference', 'web', core.browser.replace(/[^\w.]+/g, '_'));
if (!existsSync(dir)) {
  console.error(`Sem os WAV de ${core.browser} em ${dir}. Rode antes: npm run reference:web --workspace=@slowcore/audio-reference`);
  process.exit(1);
}

const r3 = (v) => (v === null || !Number.isFinite(v) ? v === -Infinity ? -999 : null : Math.round(v * 1000) / 1000);
const files = [];
(function walk(d) {
  for (const f of readdirSync(d)) {
    const p = join(d, f);
    if (statSync(p).isDirectory()) walk(p);
    else if (f.endsWith('.wav')) files.push(p);
  }
})(dir);

const out = {};
const started = Date.now();
for (const file of files.sort()) {
  const key = relative(dir, file).replace(/\\/g, '/').replace(/\.wav$/, '');
  const signal = key.split('/')[2];
  const { channels, sampleRate } = decodeWavFloat32(readFileSync(file));
  const m = {
    seconds: r3(channels[0].length / sampleRate),
    soundEndSeconds: r3(soundEndSeconds(channels, sampleRate)),
    truePeakDb: r3(truePeakDb(channels)),
  };
  if (signal.startsWith('sine-')) {
    // tom medido no meio (L+R)/2: o 8D mexe no volume de cada lado e entortaria a medida
    const mid = new Float32Array(channels[0].length);
    for (let i = 0; i < mid.length; i++) mid[i] = (channels[0][i] + channels[1][i]) / 2;
    const f = dominantFrequency(mid, sampleRate);
    const h = harmonics(mid, sampleRate, 5);
    m.frequencyHz = Math.round(f.freq * 1e4) / 1e4;
    m.amplitudeDb = r3(20 * Math.log10(f.amplitude));
    m.harmonicsDb = h.levelsDb.map(r3);
    m.thdDb = r3(h.thdDb);
  }
  if (['music', 'music-hot', 'drums', 'chord', 'pink-noise'].includes(signal)) {
    m.lufs = r3(integratedLoudness(channels, sampleRate));
  }
  if (['sweep', 'pink-noise', 'music', 'impulse'].includes(signal)) {
    m.thirdOctaveDb = thirdOctaveBandsDb(channels, sampleRate).map(r3);
  }
  if (signal === 'impulse') {
    const rt = reverbTime(channels, sampleRate);
    m.rt60 = { t20: r3(rt.t20), t30: r3(rt.t30), edt: r3(rt.edt) };
  }
  out[key] = m;
}
writeFileSync(join(pkg, 'reference/web-measures.json'), JSON.stringify({
  description: 'Medidas (N1.3) da referência web: saída do offlineRenderer da extensão no Chrome, sem normalizar.',
  browser: core.browser,
  thirdOctaveCentersHz: 'THIRD_OCTAVE_CENTERS de src/meter.ts (25 Hz a 20 kHz, base 10)',
  measures: out,
}, null, 1) + '\n');
console.log(`${files.length} arquivos medidos em ${Math.round((Date.now() - started) / 1000)} s`);
