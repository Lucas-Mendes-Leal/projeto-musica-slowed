// Grava os sinais de teste como WAV (float 32) em data/audio-reference/signals/<taxa>/,
// pasta que nunca vai para o Git. Uso: npm run signals --workspace=@slowcore/audio-reference [-- 48000]
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { generateAllSignals, encodeWavFloat32, signalFingerprint } from '../dist/index.js';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');
const rates = process.argv.slice(2).map(Number).filter((n) => n > 0);
for (const rate of rates.length ? rates : [44100, 48000]) {
  const dir = join(root, 'data', 'audio-reference', 'signals', String(rate));
  mkdirSync(dir, { recursive: true });
  for (const s of generateAllSignals(rate)) {
    writeFileSync(join(dir, `${s.id}.wav`), encodeWavFloat32(s.channels, rate));
    console.log(`${rate} ${s.id} ${(s.channels[0].length / rate).toFixed(2)}s ${signalFingerprint(s)}`);
  }
}
