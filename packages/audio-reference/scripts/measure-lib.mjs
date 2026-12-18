// Medida de um WAV da referência, usada por measure-reference.mjs e compare-references.mjs.
import { readFileSync } from 'node:fs';
import {
  decodeWavFloat32, dominantFrequency, harmonics, integratedLoudness, reverbTime,
  soundEndSeconds, thirdOctaveBandsDb, truePeakDb,
} from '../dist/index.js';

export const r3 = (v) => (v === null || !Number.isFinite(v) ? v === -Infinity ? -999 : null : Math.round(v * 1000) / 1000);

/** `signal` = id do sinal de teste (ex.: sine-1000). */
export function measureWav(file, signal) {
  const { channels, sampleRate } = decodeWavFloat32(readFileSync(file));
  return measureChannels(channels, sampleRate, signal);
}

/** O mesmo que `measureWav`, com o som já na memória (N4.8a: mede só um trecho). */
export function measureChannels(channels, sampleRate, signal) {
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
  return m;
}
