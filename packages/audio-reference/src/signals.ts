/**
 * Sinais de teste do som (N1.1 do app nativo, ADR 014).
 *
 * Todos são gerados por código, com semente fixa: rodando de novo, em qualquer máquina,
 * saem exatamente os mesmos números. Nada de música comercial. Os mesmos sinais passam
 * pelo motor web (referência "antes") e pelo motor nativo ("depois").
 */

export type StereoChannels = [Float32Array, Float32Array];

export interface TestSignal {
  id: TestSignalId;
  description: string;
  sampleRate: number;
  channels: StereoChannels;
}

export const TEST_SIGNAL_IDS = [
  'sine-100',
  'sine-440',
  'sine-1000',
  'sine-5000',
  'sine-10000',
  'sweep',
  'pink-noise',
  'impulse',
  'impulse-left',
  'chord',
  'drums',
  'music',
  'music-hot',
] as const;

export type TestSignalId = (typeof TEST_SIGNAL_IDS)[number];

export const DEFAULT_SAMPLE_RATE = 44100;

/** Nível dos senos e da varredura: −12 dBFS (amplitude 0,25). */
export const TONE_AMPLITUDE = 0.25;
export const SWEEP_START_HZ = 20;
export const SWEEP_END_HZ = 20000;
export const SWEEP_SECONDS = 10;
export const IMPULSE_AT_SECONDS = 0.1;
export const IMPULSE_AMPLITUDE = 0.5;
/** Ganho do "music-hot": +12 dB, para testar a proteção contra estouro. */
export const HOT_GAIN = 4;

const FADE_SECONDS = 0.01;

/** Gerador pseudoaleatório xorshift32 com semente fixa; devolve números em [−1, 1). */
export function createRng(seed: number): () => number {
  let s = seed >>> 0 || 1;
  return () => {
    s ^= s << 13;
    s >>>= 0;
    s ^= s >>> 17;
    s ^= s << 5;
    s >>>= 0;
    return (s / 4294967296) * 2 - 1;
  };
}

function frames(sampleRate: number, seconds: number): number {
  return Math.round(sampleRate * seconds);
}

/** Entrada e saída suaves (cosseno de 10 ms) para não haver estalo no começo e no fim. */
function applyFades(data: Float32Array, sampleRate: number): void {
  const n = Math.min(frames(sampleRate, FADE_SECONDS), Math.floor(data.length / 2));
  for (let i = 0; i < n; i++) {
    const g = 0.5 - 0.5 * Math.cos((Math.PI * i) / n);
    data[i] = (data[i] ?? 0) * g;
    const j = data.length - 1 - i;
    data[j] = (data[j] ?? 0) * g;
  }
}

function mono(data: Float32Array): StereoChannels {
  return [data, Float32Array.from(data)];
}

function sine(sampleRate: number, hz: number, seconds: number): StereoChannels {
  const out = new Float32Array(frames(sampleRate, seconds));
  for (let i = 0; i < out.length; i++) out[i] = TONE_AMPLITUDE * Math.sin((2 * Math.PI * hz * i) / sampleRate);
  applyFades(out, sampleRate);
  return mono(out);
}

/** Varredura exponencial (Farina): frequência sobe de 20 Hz a 20 kHz em 10 s. */
export function sweepFrequencyAt(seconds: number): number {
  return SWEEP_START_HZ * Math.exp((seconds / SWEEP_SECONDS) * Math.log(SWEEP_END_HZ / SWEEP_START_HZ));
}

function sweep(sampleRate: number): StereoChannels {
  const out = new Float32Array(frames(sampleRate, SWEEP_SECONDS));
  const k = Math.log(SWEEP_END_HZ / SWEEP_START_HZ);
  const a = (2 * Math.PI * SWEEP_START_HZ * SWEEP_SECONDS) / k;
  for (let i = 0; i < out.length; i++) {
    const t = i / sampleRate;
    out[i] = TONE_AMPLITUDE * Math.sin(a * (Math.exp((t / SWEEP_SECONDS) * k) - 1));
  }
  applyFades(out, sampleRate);
  return mono(out);
}

/** Ruído rosa (mesma energia por oitava) pelo filtro de Paul Kellet, normalizado para −20 dBFS RMS. */
function pinkChannel(sampleRate: number, seconds: number, seed: number): Float32Array {
  const rng = createRng(seed);
  const out = new Float32Array(frames(sampleRate, seconds));
  let b0 = 0, b1 = 0, b2 = 0, b3 = 0, b4 = 0, b5 = 0, b6 = 0;
  for (let i = 0; i < out.length; i++) {
    const w = rng();
    b0 = 0.99886 * b0 + w * 0.0555179;
    b1 = 0.99332 * b1 + w * 0.0750759;
    b2 = 0.969 * b2 + w * 0.153852;
    b3 = 0.8665 * b3 + w * 0.3104856;
    b4 = 0.55 * b4 + w * 0.5329522;
    b5 = -0.7616 * b5 - w * 0.016898;
    out[i] = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362;
    b6 = w * 0.115926;
  }
  let sum = 0;
  for (const v of out) sum += v * v;
  const gain = 0.1 / Math.sqrt(sum / out.length);
  for (let i = 0; i < out.length; i++) out[i] = (out[i] ?? 0) * gain;
  applyFades(out, sampleRate);
  return out;
}

function impulse(sampleRate: number, leftOnly: boolean): StereoChannels {
  const n = frames(sampleRate, 5);
  const l = new Float32Array(n);
  const r = new Float32Array(n);
  const at = frames(sampleRate, IMPULSE_AT_SECONDS);
  l[at] = IMPULSE_AMPLITUDE;
  if (!leftOnly) r[at] = IMPULSE_AMPLITUDE;
  return [l, r];
}

/** Acorde de lá menor com oitava, cada nota a −18 dBFS, com ataque e queda lentos. */
function chord(sampleRate: number): StereoChannels {
  const notes = [220, 261.6256, 329.6276, 440];
  const out = new Float32Array(frames(sampleRate, 4));
  for (let i = 0; i < out.length; i++) {
    const t = i / sampleRate;
    const env = Math.min(1, t / 0.3) * Math.min(1, (4 - t) / 0.8);
    let v = 0;
    for (const f of notes) v += 0.125 * Math.sin(2 * Math.PI * f * t);
    out[i] = v * env;
  }
  applyFades(out, sampleRate);
  return mono(out);
}

function addDrums(l: Float32Array, r: Float32Array, sampleRate: number, bpm: number, gain: number, seed: number): void {
  const rng = createRng(seed);
  const beat = (60 / bpm) * sampleRate;
  const total = l.length;
  let hpPrev = 0;
  for (let step = 0; step * (beat / 2) < total; step++) {
    const start = Math.round(step * (beat / 2));
    const inBar = step % 8;
    const kick = inBar === 0 || inBar === 4 || inBar === 5;
    const snare = inBar === 2 || inBar === 6;
    const len = Math.min(Math.round(0.25 * sampleRate), total - start);
    for (let k = 0; k < len; k++) {
      const t = k / sampleRate;
      let v = 0;
      if (kick) {
        const f = 50 + 100 * Math.exp(-t * 30);
        v += 0.9 * Math.sin(2 * Math.PI * f * t) * Math.exp(-t * 12);
      }
      const n = rng();
      if (snare) v += (0.45 * n + 0.3 * Math.sin(2 * Math.PI * 180 * t)) * Math.exp(-t * 18);
      // chimbal em todo meio tempo: ruído com agudos (diferença entre amostras), queda rápida
      const hp = n - hpPrev;
      hpPrev = n;
      v += 0.12 * hp * Math.exp(-t * 60);
      const idx = start + k;
      l[idx] = (l[idx] ?? 0) + v * gain;
      r[idx] = (r[idx] ?? 0) + v * gain * (snare ? 0.9 : 1);
    }
  }
}

function drums(sampleRate: number): StereoChannels {
  const l = new Float32Array(frames(sampleRate, 8));
  const r = new Float32Array(l.length);
  addDrums(l, r, sampleRate, 120, 0.6, 0x5eed0d);
  applyFades(l, sampleRate);
  applyFades(r, sampleRate);
  return [l, r];
}

/** Trecho musical sintético: baixo, acordes abertos no estéreo, melodia e bateria; pico em −3 dBFS. */
function music(sampleRate: number): StereoChannels {
  const seconds = 12;
  const l = new Float32Array(frames(sampleRate, seconds));
  const r = new Float32Array(l.length);
  const bpm = 90;
  const beatS = 60 / bpm;
  // lá menor, fá, dó, sol (um compasso de 4 tempos cada)
  const roots = [110, 87.3071, 130.8128, 97.9989];
  const thirds = [1.189207, 1.259921, 1.259921, 1.259921];
  const melody = [659.2551, 587.3295, 523.2511, 493.8833, 523.2511, 587.3295, 659.2551, 783.9909];
  for (let i = 0; i < l.length; i++) {
    const t = i / sampleRate;
    const bar = Math.floor(t / (4 * beatS)) % 4;
    const root = roots[bar] ?? 110;
    const third = thirds[bar] ?? 1.2;
    const beatPos = (t / beatS) % 1;
    const bass = 0.22 * Math.sin(2 * Math.PI * root * t) * (0.6 + 0.4 * Math.exp(-beatPos * 4));
    const padL = 0.07 * (Math.sin(2 * Math.PI * root * 2 * t) + Math.sin(2 * Math.PI * root * 2 * third * t));
    const padR = 0.07 * (Math.sin(2 * Math.PI * root * 2 * t * 1.003) + Math.sin(2 * Math.PI * root * 3 * t));
    const note = melody[Math.floor(t / (beatS / 2)) % melody.length] ?? 440;
    const notePos = (t / (beatS / 2)) % 1;
    const lead = 0.09 * Math.sin(2 * Math.PI * note * t + 0.8 * Math.sin(2 * Math.PI * note * 2 * t)) * Math.exp(-notePos * 2.5);
    l[i] = bass + padL + lead * 0.8;
    r[i] = bass + padR + lead;
  }
  addDrums(l, r, sampleRate, bpm, 0.35, 0x5eed2a);
  applyFades(l, sampleRate);
  applyFades(r, sampleRate);
  let peak = 0;
  for (let i = 0; i < l.length; i++) peak = Math.max(peak, Math.abs(l[i] ?? 0), Math.abs(r[i] ?? 0));
  const g = 0.7079458 / peak; // −3 dBFS
  for (let i = 0; i < l.length; i++) {
    l[i] = (l[i] ?? 0) * g;
    r[i] = (r[i] ?? 0) * g;
  }
  return [l, r];
}

const DESCRIPTIONS: Record<TestSignalId, string> = {
  'sine-100': 'Seno de 100 Hz a −12 dBFS, 3 s',
  'sine-440': 'Seno de 440 Hz a −12 dBFS, 3 s',
  'sine-1000': 'Seno de 1 kHz a −12 dBFS, 3 s',
  'sine-5000': 'Seno de 5 kHz a −12 dBFS, 3 s',
  'sine-10000': 'Seno de 10 kHz a −12 dBFS, 3 s',
  sweep: 'Varredura exponencial de 20 Hz a 20 kHz a −12 dBFS, 10 s',
  'pink-noise': 'Ruído rosa a −20 dBFS RMS, canais independentes, 5 s',
  impulse: 'Impulso de 0,5 em 0,1 s nos dois canais, 5 s (para medir o reverb)',
  'impulse-left': 'Impulso só no canal esquerdo, 5 s (para ver a mistura estéreo)',
  chord: 'Acorde de lá menor com oitava, 4 s',
  drums: 'Bateria sintética (bumbo, caixa, chimbal) a 120 BPM, 8 s',
  music: 'Trecho musical sintético (baixo, acordes, melodia, bateria) a 90 BPM, pico −3 dBFS, 12 s',
  'music-hot': 'O trecho musical +12 dB (passa de 0 dBFS), para testar a proteção contra estouro',
};

export function generateSignal(id: TestSignalId, sampleRate: number = DEFAULT_SAMPLE_RATE): TestSignal {
  let channels: StereoChannels;
  switch (id) {
    case 'sine-100': channels = sine(sampleRate, 100, 3); break;
    case 'sine-440': channels = sine(sampleRate, 440, 3); break;
    case 'sine-1000': channels = sine(sampleRate, 1000, 3); break;
    case 'sine-5000': channels = sine(sampleRate, 5000, 3); break;
    case 'sine-10000': channels = sine(sampleRate, 10000, 3); break;
    case 'sweep': channels = sweep(sampleRate); break;
    case 'pink-noise': channels = [pinkChannel(sampleRate, 5, 0x50494e4b), pinkChannel(sampleRate, 5, 0x52494748)]; break;
    case 'impulse': channels = impulse(sampleRate, false); break;
    case 'impulse-left': channels = impulse(sampleRate, true); break;
    case 'chord': channels = chord(sampleRate); break;
    case 'drums': channels = drums(sampleRate); break;
    case 'music': channels = music(sampleRate); break;
    case 'music-hot': {
      const [l, r] = music(sampleRate);
      channels = [l.map((v) => v * HOT_GAIN), r.map((v) => v * HOT_GAIN)];
      break;
    }
  }
  return { id, description: DESCRIPTIONS[id], sampleRate, channels };
}

export function generateAllSignals(sampleRate: number = DEFAULT_SAMPLE_RATE): TestSignal[] {
  return TEST_SIGNAL_IDS.map((id) => generateSignal(id, sampleRate));
}

/**
 * Impressão digital do sinal (FNV-1a de 32 bits sobre os bits exatos das amostras).
 * Serve para provar que o gerador não mudou: qualquer diferença num único bit muda o valor.
 */
export function signalFingerprint(signal: Pick<TestSignal, 'channels' | 'sampleRate'>): string {
  let h = 0x811c9dc5;
  const mix = (byte: number) => {
    h ^= byte;
    h = Math.imul(h, 0x01000193) >>> 0;
  };
  const sr = signal.sampleRate >>> 0;
  for (let k = 0; k < 4; k++) mix((sr >>> (8 * k)) & 0xff);
  for (const ch of signal.channels) {
    const bytes = new Uint8Array(ch.buffer, ch.byteOffset, ch.byteLength);
    for (const b of bytes) mix(b);
  }
  return h.toString(16).padStart(8, '0');
}
