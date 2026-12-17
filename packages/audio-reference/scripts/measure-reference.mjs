// N1.3 — mede os WAV da referência web (gerados por `npm run reference:web`) com o medidor
// compartilhado e grava reference/web-measures.json (vai para o Git). É esse arquivo que o
// motor nativo vai ter que repetir dentro dos limites da ADR 014.
// Uso: npm run reference:measure --workspace=@slowcore/audio-reference
import { readFileSync, readdirSync, statSync, writeFileSync, existsSync } from 'node:fs';
import { dirname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { measureWav } from './measure-lib.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const pkg = resolve(here, '..');
const root = resolve(pkg, '../..');
const core = JSON.parse(readFileSync(join(pkg, 'reference/web-core.json'), 'utf8'));
const dir = join(root, 'data', 'audio-reference', 'web', core.browser.replace(/[^\w.]+/g, '_'));
if (!existsSync(dir)) {
  console.error(`Sem os WAV de ${core.browser} em ${dir}. Rode antes: npm run reference:web --workspace=@slowcore/audio-reference`);
  process.exit(1);
}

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
  const m = measureWav(file, signal);
  out[key] = m;
}
writeFileSync(join(pkg, 'reference/web-measures.json'), JSON.stringify({
  description: 'Medidas (N1.3) da referência web: saída do offlineRenderer da extensão no Chrome, sem normalizar.',
  browser: core.browser,
  thirdOctaveCentersHz: 'THIRD_OCTAVE_CENTERS de src/meter.ts (25 Hz a 20 kHz, base 10)',
  measures: out,
}, null, 1) + '\n');
console.log(`${files.length} arquivos medidos em ${Math.round((Date.now() - started) / 1000)} s`);
