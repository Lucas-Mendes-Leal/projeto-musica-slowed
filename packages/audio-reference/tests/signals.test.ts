import { describe, expect, it } from 'vitest';
import fingerprints from './fingerprints.json';
import {
  createRng,
  decodeWavFloat32,
  encodeWavFloat32,
  encodeWavPcm16,
  generateAllSignals,
  generateSignal,
  HOT_GAIN,
  IMPULSE_AMPLITUDE,
  IMPULSE_AT_SECONDS,
  quantizeToInt16,
  signalFingerprint,
  sweepFrequencyAt,
  TEST_SIGNAL_IDS,
  TONE_AMPLITUDE,
  type TestSignalId,
} from '../src/index.js';

const SR = 44100;

function sameSamples(a: Float32Array, b: Float32Array): boolean {
  if (a.length !== b.length) return false;
  for (let i = 0; i < a.length; i++) if (a[i] !== b[i]) return false;
  return true;
}

function peak(a: Float32Array): number {
  let p = 0;
  for (const v of a) p = Math.max(p, Math.abs(v));
  return p;
}

/** Frequência média por cruzamentos de zero subindo, num trecho. */
function zeroCrossingHz(a: Float32Array, sampleRate: number, from: number, to: number): number {
  let count = 0;
  let first = -1;
  let last = -1;
  for (let i = from + 1; i < to; i++) {
    if ((a[i - 1] ?? 0) < 0 && (a[i] ?? 0) >= 0) {
      if (first < 0) first = i;
      last = i;
      count++;
    }
  }
  return ((count - 1) * sampleRate) / (last - first);
}

/** Energia por banda de oitava com FFT simples (radix-2), média de vários trechos. */
function octaveBandsDb(a: Float32Array, sampleRate: number, centers: number[]): number[] {
  const n = 8192;
  const energy = centers.map(() => 0);
  for (let start = 0; start + n <= a.length; start += n) {
    const re = new Float64Array(n);
    const im = new Float64Array(n);
    for (let i = 0; i < n; i++) re[i] = (a[start + i] ?? 0) * (0.5 - 0.5 * Math.cos((2 * Math.PI * i) / n));
    for (let i = 1, j = 0; i < n; i++) {
      let bit = n >> 1;
      for (; j & bit; bit >>= 1) j ^= bit;
      j ^= bit;
      if (i < j) {
        [re[i], re[j]] = [re[j] ?? 0, re[i] ?? 0];
        [im[i], im[j]] = [im[j] ?? 0, im[i] ?? 0];
      }
    }
    for (let len = 2; len <= n; len <<= 1) {
      const ang = (-2 * Math.PI) / len;
      for (let i = 0; i < n; i += len) {
        for (let k = 0; k < len / 2; k++) {
          const wr = Math.cos(ang * k);
          const wi = Math.sin(ang * k);
          const a2 = i + k + len / 2;
          const tr = (re[a2] ?? 0) * wr - (im[a2] ?? 0) * wi;
          const ti = (re[a2] ?? 0) * wi + (im[a2] ?? 0) * wr;
          re[a2] = (re[i + k] ?? 0) - tr;
          im[a2] = (im[i + k] ?? 0) - ti;
          re[i + k] = (re[i + k] ?? 0) + tr;
          im[i + k] = (im[i + k] ?? 0) + ti;
        }
      }
    }
    centers.forEach((c, b) => {
      const lo = Math.round(((c / Math.SQRT2) * n) / sampleRate);
      const hi = Math.round(((c * Math.SQRT2) * n) / sampleRate);
      for (let k = lo; k < hi; k++) energy[b] = (energy[b] ?? 0) + (re[k] ?? 0) ** 2 + (im[k] ?? 0) ** 2;
    });
  }
  return energy.map((e) => 10 * Math.log10(e));
}

describe('gerador de sinais de teste (N1.1)', () => {
  it('gera todos os sinais, estéreo, finitos e com o tamanho certo', () => {
    for (const s of generateAllSignals(SR)) {
      const [l, r] = s.channels;
      expect(l.length).toBe(r.length);
      expect(l.length).toBeGreaterThan(SR);
      expect(s.sampleRate).toBe(SR);
      expect(s.description.length).toBeGreaterThan(5);
      let bad = 0;
      for (const ch of s.channels) for (const v of ch) if (!Number.isFinite(v)) bad++;
      expect(bad).toBe(0);
      expect(peak(l) + peak(r)).toBeGreaterThan(0);
    }
  });

  it('é sempre igual: duas gerações dão os mesmos bits', () => {
    for (const id of TEST_SIGNAL_IDS) {
      const a = generateSignal(id, SR);
      const b = generateSignal(id, SR);
      expect(signalFingerprint(a)).toBe(signalFingerprint(b));
    }
  });

  it('bate com as impressões digitais guardadas (mudar o gerador exige atualizar o arquivo de propósito)', () => {
    const saved = fingerprints as Record<string, Record<string, string>>;
    for (const rate of [44100, 48000]) {
      for (const id of TEST_SIGNAL_IDS) {
        expect(`${rate}/${id}=${signalFingerprint(generateSignal(id, rate))}`).toBe(`${rate}/${id}=${saved[String(rate)]?.[id]}`);
      }
    }
  });

  it('senos: frequência exata, nível −12 dBFS e começo/fim em zero', () => {
    for (const hz of [100, 440, 1000, 5000, 10000]) {
      const s = generateSignal(`sine-${hz}` as TestSignalId, SR);
      const [l, r] = s.channels;
      const measured = zeroCrossingHz(l, SR, SR / 2, SR * 2.5);
      expect(Math.abs(measured / hz - 1)).toBeLessThan(0.0005);
      expect(peak(l)).toBeGreaterThan(TONE_AMPLITUDE * 0.99);
      expect(peak(l)).toBeLessThanOrEqual(TONE_AMPLITUDE + 1e-6);
      expect(Math.abs(l[0] ?? 1)).toBe(0);
      expect(Math.abs(l[l.length - 1] ?? 1)).toBe(0);
      expect(sameSamples(r, l)).toBe(true);
    }
  });

  it('varredura: começa grave, passa por ~632 Hz no meio e termina aguda', () => {
    const [l] = generateSignal('sweep', SR).channels;
    const mid = zeroCrossingHz(l, SR, Math.round(4.95 * SR), Math.round(5.05 * SR));
    expect(Math.abs(mid / sweepFrequencyAt(5) - 1)).toBeLessThan(0.02);
    expect(Math.abs(sweepFrequencyAt(5) - Math.sqrt(20 * 20000))).toBeLessThan(0.01);
    for (const [from, to] of [[0.9, 1.1], [9.74, 9.76]] as const) {
      const hz = zeroCrossingHz(l, SR, Math.round(from * SR), Math.round(to * SR));
      expect(Math.abs(hz / sweepFrequencyAt((from + to) / 2) - 1)).toBeLessThan(0.03);
    }
    expect(sweepFrequencyAt(0)).toBeCloseTo(20, 6);
    expect(sweepFrequencyAt(10)).toBeCloseTo(20000, 3);
  });

  it('ruído rosa: mesma energia por oitava (±1,5 dB), −20 dBFS e canais independentes', () => {
    const [l, r] = generateSignal('pink-noise', SR).channels;
    const bands = octaveBandsDb(l, SR, [125, 250, 500, 1000, 2000, 4000, 8000]);
    const mean = bands.reduce((a, b) => a + b, 0) / bands.length;
    for (const b of bands) expect(Math.abs(b - mean)).toBeLessThan(1.5);
    let sl = 0, sr = 0, slr = 0;
    for (let i = 0; i < l.length; i++) {
      sl += (l[i] ?? 0) ** 2;
      sr += (r[i] ?? 0) ** 2;
      slr += (l[i] ?? 0) * (r[i] ?? 0);
    }
    const rmsDb = 10 * Math.log10(sl / l.length);
    expect(Math.abs(rmsDb + 20)).toBeLessThan(0.1);
    expect(Math.abs(slr / Math.sqrt(sl * sr))).toBeLessThan(0.05);
  });

  it('impulso: uma única amostra de 0,5 em 0,1 s; o "esquerdo" deixa o direito mudo', () => {
    const at = Math.round(IMPULSE_AT_SECONDS * SR);
    const [l, r] = generateSignal('impulse', SR).channels;
    for (const ch of [l, r]) {
      expect(ch[at]).toBe(IMPULSE_AMPLITUDE);
      expect(ch.filter((v) => v !== 0).length).toBe(1);
    }
    const [l2, r2] = generateSignal('impulse-left', SR).channels;
    expect(l2[at]).toBe(IMPULSE_AMPLITUDE);
    expect(peak(r2)).toBe(0);
    expect(l2.length).toBe(5 * SR);
  });

  it('trecho musical com pico em −3 dBFS e a versão quente +12 dB acima de 0 dBFS', () => {
    const music = generateSignal('music', SR).channels;
    const p = Math.max(peak(music[0]), peak(music[1]));
    expect(20 * Math.log10(p)).toBeCloseTo(-3, 1);
    const hot = generateSignal('music-hot', SR).channels;
    expect(Math.max(peak(hot[0]), peak(hot[1]))).toBeCloseTo(p * HOT_GAIN, 4);
    expect(peak(hot[0])).toBeGreaterThan(1);
    // estéreo de verdade (acordes diferentes em cada lado)
    expect(sameSamples(music[0], music[1])).toBe(false);
  });

  it('bateria e acorde ficam abaixo de 0 dBFS', () => {
    for (const id of ['drums', 'chord'] as const) {
      const [l, r] = generateSignal(id, SR).channels;
      expect(Math.max(peak(l), peak(r))).toBeLessThan(1);
    }
  });

  it('o gerador aleatório é previsível e fica entre −1 e 1', () => {
    const a = createRng(42);
    const b = createRng(42);
    for (let i = 0; i < 1000; i++) {
      const v = a();
      expect(v).toBe(b());
      expect(v).toBeGreaterThanOrEqual(-1);
      expect(v).toBeLessThan(1);
    }
    expect(createRng(1)()).not.toBe(createRng(2)());
  });

  it('WAV float 32 ida e volta sem perder nenhum bit', () => {
    const s = generateSignal('music-hot', 48000);
    const bytes = encodeWavFloat32(s.channels, 48000);
    expect(String.fromCharCode(...bytes.subarray(0, 4))).toBe('RIFF');
    const back = decodeWavFloat32(bytes);
    expect(back.sampleRate).toBe(48000);
    expect(signalFingerprint({ channels: back.channels, sampleRate: 48000 })).toBe(signalFingerprint(s));
  });

  it('16 bits igual ao motor nativo: arredonda, empate para o par e trava (N4.1b)', () => {
    expect(quantizeToInt16(0)).toBe(0);
    expect(quantizeToInt16(1)).toBe(32767);
    expect(quantizeToInt16(-1)).toBe(-32768);
    expect(quantizeToInt16(4)).toBe(32767);
    expect(quantizeToInt16(-4)).toBe(-32768);
    expect(quantizeToInt16(0.5 / 32768)).toBe(0);
    expect(quantizeToInt16(1.5 / 32768)).toBe(2);
    expect(quantizeToInt16(-1.5 / 32768)).toBe(-2);
    expect(quantizeToInt16(1.4 / 32768)).toBe(1);
    // ida e volta: todo valor de 16 bits sobrevive a /32768 e quantizeToInt16
    for (let n = -32768; n <= 32767; n++) expect(quantizeToInt16(Math.fround(n / 32768))).toBe(n);
  });

  it('WAV PCM 16 bits estéreo com cabeçalho certo (N4.1b)', () => {
    const s = generateSignal('impulse-left', 44100);
    const bytes = encodeWavPcm16(s.channels, 44100);
    const v = new DataView(bytes.buffer);
    expect(v.getUint16(20, true)).toBe(1);
    expect(v.getUint16(22, true)).toBe(2);
    expect(v.getUint16(34, true)).toBe(16);
    expect(v.getUint32(40, true)).toBe(s.channels[0].length * 4);
    const at = Math.round(IMPULSE_AT_SECONDS * 44100);
    expect(v.getInt16(44 + at * 4, true)).toBe(quantizeToInt16(s.channels[0][at]!));
    expect(v.getInt16(44 + at * 4 + 2, true)).toBe(0);
  });
});
