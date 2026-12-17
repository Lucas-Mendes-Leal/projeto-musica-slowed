/**
 * Medidas de som compartilhadas pelos testes de equivalência (Fase 18, N1.3): duração,
 * frequência e harmônicos, espectro por 1/3 de oitava, tempo de queda do reverb (RT60),
 * volume (LUFS, BS.1770-4), comparação amostra a amostra e pico verdadeiro. As mesmas
 * contas medem a saída do motor web e a do nativo.
 *
 * Pico verdadeiro (o pico "entre as amostras", que é o que o conversor do
 * aparelho realmente desenha), usado na trava de pico do motor web e no limite de
 * Segurança da ADR 014 (≤ −1 dBTP).
 */

/** Meia largura do filtro de interpolação (em amostras originais). */
const HALF_TAPS = 64;
/** Janela de Kaiser: resposta plana até ~20 kHz a 44,1 kHz com 128 pontos. */
const KAISER_BETA = 8;

function besselI0(x: number): number {
  let sum = 1;
  let term = 1;
  for (let k = 1; k < 50; k++) {
    term *= (x / (2 * k)) * (x / (2 * k));
    sum += term;
    if (term < 1e-12 * sum) break;
  }
  return sum;
}

function kaiser(x: number): number {
  // x em [-1, 1]
  if (Math.abs(x) >= 1) return 0;
  return besselI0(KAISER_BETA * Math.sqrt(1 - x * x)) / besselI0(KAISER_BETA);
}

function buildPhaseKernels(oversample: number): Float64Array[] {
  const kernels: Float64Array[] = [];
  for (let p = 1; p < oversample; p++) {
    const frac = p / oversample;
    const k = new Float64Array(2 * HALF_TAPS);
    for (let j = 0; j < 2 * HALF_TAPS; j++) {
      // amostra x[n - HALF_TAPS + 1 + j], distância até o ponto n + frac
      const d = j - HALF_TAPS + 1 - frac;
      const sinc = d === 0 ? 1 : Math.sin(Math.PI * d) / (Math.PI * d);
      const v = sinc * kaiser(d / (HALF_TAPS + 1));
      k[j] = v;
    }
    kernels.push(k);
  }
  return kernels;
}

const kernelCache = new Map<number, Float64Array[]>();

/**
 * Pico verdadeiro (linear) de um ou mais canais: o maior valor absoluto entre as amostras
 * e os pontos interpolados (sobreamostragem `oversample`x, filtro sinc janelado).
 */
export function truePeak(channels: readonly Float32Array[], oversample = 4): number {
  let kernels = kernelCache.get(oversample);
  if (!kernels) {
    kernels = buildPhaseKernels(oversample);
    kernelCache.set(oversample, kernels);
  }
  let peak = 0;
  for (const x of channels) {
    const n = x.length;
    for (let i = 0; i < n; i++) {
      const a = Math.abs(x[i] ?? 0);
      if (a > peak) peak = a;
    }
    // Só interpola onde pode haver um pico novo: perto de amostras altas.
    const gate = peak * 0.5;
    for (let i = 0; i + 1 < n; i++) {
      if (Math.abs(x[i] ?? 0) < gate && Math.abs(x[i + 1] ?? 0) < gate) continue;
      for (const k of kernels) {
        let acc = 0;
        const start = i - HALF_TAPS + 1;
        for (let j = 0; j < k.length; j++) {
          const idx = start + j;
          if (idx < 0 || idx >= n) continue;
          acc += (k[j] ?? 0) * (x[idx] ?? 0);
        }
        const a = Math.abs(acc);
        if (a > peak) peak = a;
      }
    }
  }
  return peak;
}

export function toDb(linear: number): number {
  return linear > 0 ? 20 * Math.log10(linear) : -Infinity;
}

/** Pico verdadeiro em dBTP. */
export function truePeakDb(channels: readonly Float32Array[], oversample = 4): number {
  return toDb(truePeak(channels, oversample));
}

// ---------------------------------------------------------------------------
// FFT e utilidades
// ---------------------------------------------------------------------------

/** FFT complexa radix-2 no lugar (tamanho potência de 2). */
export function fftInPlace(re: Float64Array, im: Float64Array): void {
  const n = re.length;
  for (let i = 1, j = 0; i < n; i++) {
    let bit = n >> 1;
    for (; j & bit; bit >>= 1) j ^= bit;
    j ^= bit;
    if (i < j) {
      const tr = re[i]!;
      re[i] = re[j]!;
      re[j] = tr;
      const ti = im[i]!;
      im[i] = im[j]!;
      im[j] = ti;
    }
  }
  for (let len = 2; len <= n; len <<= 1) {
    const ang = (-2 * Math.PI) / len;
    const wr = Math.cos(ang);
    const wi = Math.sin(ang);
    for (let i = 0; i < n; i += len) {
      let cr = 1;
      let ci = 0;
      for (let k = 0; k < len / 2; k++) {
        const a = i + k;
        const b = a + len / 2;
        const xr = re[b]! * cr - im[b]! * ci;
        const xi = re[b]! * ci + im[b]! * cr;
        re[b] = re[a]! - xr;
        im[b] = im[a]! - xi;
        re[a] = re[a]! + xr;
        im[a] = im[a]! + xi;
        const ncr = cr * wr - ci * wi;
        ci = cr * wi + ci * wr;
        cr = ncr;
      }
    }
  }
}

function hann(n: number): Float64Array {
  const w = new Float64Array(n);
  for (let i = 0; i < n; i++) w[i] = 0.5 - 0.5 * Math.cos((2 * Math.PI * i) / n);
  return w;
}

function largestPowerOfTwo(n: number): number {
  let p = 1;
  while (p * 2 <= n) p *= 2;
  return p;
}

/** Duração em segundos. */
export function durationSeconds(frames: number, sampleRate: number): number {
  return frames / sampleRate;
}

/** Instante da última amostra acima de `thresholdDb` (fim real do som, cauda incluída). */
export function soundEndSeconds(channels: readonly Float32Array[], sampleRate: number, thresholdDb = -80): number {
  const limit = Math.pow(10, thresholdDb / 20);
  let last = -1;
  for (const x of channels) {
    for (let i = x.length - 1; i > last; i--) {
      if (Math.abs(x[i]!) > limit) {
        last = i;
        break;
      }
    }
  }
  return (last + 1) / sampleRate;
}

// ---------------------------------------------------------------------------
// Frequência e harmônicos (seno)
// ---------------------------------------------------------------------------

interface Segment {
  data: Float64Array;
  window: Float64Array;
}

/** Trecho central (potência de 2, até 2^16) com janela Hann, para medir tons. */
function centralSegment(x: Float32Array, maxSize = 65536): Segment {
  const n = Math.min(maxSize, largestPowerOfTwo(Math.floor(x.length * 0.8)));
  const start = Math.floor((x.length - n) / 2);
  const data = new Float64Array(n);
  for (let i = 0; i < n; i++) data[i] = x[start + i]!;
  return { data, window: hann(n) };
}

/** Módulo da transformada (DTFT) do trecho com janela, numa frequência qualquer. */
function dtftMagnitude(seg: Segment, freq: number, sampleRate: number): number {
  const w = (2 * Math.PI * freq) / sampleRate;
  // recorrência de Goertzel generalizada (estável em double)
  const cw = Math.cos(w);
  const sw = Math.sin(w);
  let cr = 1;
  let ci = 0;
  let accR = 0;
  let accI = 0;
  const { data, window } = seg;
  for (let i = 0; i < data.length; i++) {
    const v = data[i]! * window[i]!;
    accR += v * cr;
    accI -= v * ci;
    const ncr = cr * cw - ci * sw;
    ci = cr * sw + ci * cw;
    cr = ncr;
    if ((i & 1023) === 1023) {
      // renormaliza a fase para não acumular erro
      const t = w * (i + 1);
      cr = Math.cos(t);
      ci = Math.sin(t);
    }
  }
  // amplitude do seno = 2·|X| / soma da janela
  let sumW = 0;
  for (let i = 0; i < window.length; i++) sumW += window[i]!;
  return (2 * Math.hypot(accR, accI)) / sumW;
}

/** Procura o máximo da DTFT entre `lo` e `hi` (busca da seção áurea). */
function refinePeak(seg: Segment, lo: number, hi: number, sampleRate: number): { freq: number; amplitude: number } {
  const g = (Math.sqrt(5) - 1) / 2;
  let a = lo;
  let b = hi;
  let c = b - g * (b - a);
  let d = a + g * (b - a);
  let fc = dtftMagnitude(seg, c, sampleRate);
  let fd = dtftMagnitude(seg, d, sampleRate);
  for (let it = 0; it < 60 && b - a > 1e-7; it++) {
    if (fc > fd) {
      b = d;
      d = c;
      fd = fc;
      c = b - g * (b - a);
      fc = dtftMagnitude(seg, c, sampleRate);
    } else {
      a = c;
      c = d;
      fc = fd;
      d = a + g * (b - a);
      fd = dtftMagnitude(seg, d, sampleRate);
    }
  }
  const freq = (a + b) / 2;
  return { freq, amplitude: dtftMagnitude(seg, freq, sampleRate) };
}

/**
 * Frequência do tom mais forte (Hz), com precisão bem abaixo de 1 cent: acha o pico na
 * FFT e refina na transformada contínua.
 */
export function dominantFrequency(x: Float32Array, sampleRate: number): { freq: number; amplitude: number } {
  const seg = centralSegment(x);
  const n = seg.data.length;
  const re = new Float64Array(n);
  const im = new Float64Array(n);
  for (let i = 0; i < n; i++) re[i] = seg.data[i]! * seg.window[i]!;
  fftInPlace(re, im);
  let best = 1;
  let bestMag = 0;
  for (let k = 1; k < n / 2; k++) {
    const m = re[k]! * re[k]! + im[k]! * im[k]!;
    if (m > bestMag) {
      bestMag = m;
      best = k;
    }
  }
  const bin = sampleRate / n;
  return refinePeak(seg, Math.max(0, (best - 1) * bin), (best + 1) * bin, sampleRate);
}

/** Diferença em cents entre duas frequências. */
export function cents(measured: number, expected: number): number {
  return 1200 * Math.log2(measured / expected);
}

/**
 * Nível de cada harmônico (2º ao `count`º) em dB relativo à fundamental, e a distorção
 * harmônica total (THD, em dB). Harmônicos acima de Nyquist ficam de fora.
 */
export function harmonics(
  x: Float32Array,
  sampleRate: number,
  count = 5,
): { fundamental: number; levelsDb: number[]; thdDb: number } {
  const seg = centralSegment(x);
  const f0 = dominantFrequency(x, sampleRate);
  const bin = sampleRate / seg.data.length;
  const levelsDb: number[] = [];
  let sum = 0;
  for (let h = 2; h <= count; h++) {
    const f = f0.freq * h;
    if (f >= sampleRate / 2 - 2 * bin) break;
    const p = refinePeak(seg, f - 1.5 * bin, f + 1.5 * bin, sampleRate);
    levelsDb.push(20 * Math.log10(Math.max(p.amplitude, 1e-12) / f0.amplitude));
    sum += (p.amplitude / f0.amplitude) ** 2;
  }
  return { fundamental: f0.freq, levelsDb, thdDb: sum > 0 ? 10 * Math.log10(sum) : -Infinity };
}

// ---------------------------------------------------------------------------
// Espectro por 1/3 de oitava
// ---------------------------------------------------------------------------

/** Centros das bandas de 1/3 de oitava (base 10, IEC 61260), de 25 Hz a 20 kHz. */
export const THIRD_OCTAVE_CENTERS: readonly number[] = Array.from({ length: 30 }, (_, i) =>
  1000 * Math.pow(10, (i - 16) / 10),
);

/**
 * Nível de cada banda de 1/3 de oitava em dB (valor quadrático médio da banda, média dos
 * canais): um seno de amplitude A dá 20·log10(A/√2) na sua banda. Welch com Hann de 16384
 * pontos e metade de sobreposição. Bandas acima de Nyquist voltam como null.
 */
export function thirdOctaveBandsDb(
  channels: readonly Float32Array[],
  sampleRate: number,
  frameSize = 16384,
): (number | null)[] {
  const w = hann(frameSize);
  let sumW2 = 0;
  for (let i = 0; i < frameSize; i++) sumW2 += w[i]! * w[i]!;
  const power = new Float64Array(frameSize / 2 + 1);
  let frames = 0;
  const re = new Float64Array(frameSize);
  const im = new Float64Array(frameSize);
  for (const x of channels) {
    const hop = frameSize / 2;
    const count = x.length < frameSize ? 1 : Math.floor((x.length - frameSize) / hop) + 1;
    for (let f = 0; f < count; f++) {
      const start = f * hop;
      for (let i = 0; i < frameSize; i++) {
        re[i] = (x[start + i] ?? 0) * w[i]!;
        im[i] = 0;
      }
      fftInPlace(re, im);
      for (let k = 0; k <= frameSize / 2; k++) {
        const m = re[k]! * re[k]! + im[k]! * im[k]!;
        power[k] = power[k]! + (k === 0 || k === frameSize / 2 ? m : 2 * m);
      }
      frames++;
    }
  }
  const scale = 1 / (frames * frameSize * sumW2);
  const bin = sampleRate / frameSize;
  return THIRD_OCTAVE_CENTERS.map((fc) => {
    const lo = fc * Math.pow(10, -1 / 20);
    const hi = fc * Math.pow(10, 1 / 20);
    if (hi > sampleRate / 2) return null;
    let p = 0;
    for (let k = Math.ceil(lo / bin); k * bin < hi; k++) p += power[k] ?? 0;
    p *= scale;
    return p > 0 ? 10 * Math.log10(p) : -200;
  });
}

// ---------------------------------------------------------------------------
// Tempo de queda do reverb (RT60)
// ---------------------------------------------------------------------------

/**
 * Tempo de queda de 60 dB a partir da resposta a um impulso (integração de Schroeder):
 * `t20` usa a reta de -5 a -25 dB e `t30` de -5 a -35 dB (ambos × para 60 dB); `edt` usa
 * de 0 a -10 dB. Começa no ponto mais alto (o som direto). null quando a queda não chega lá.
 */
export function reverbTime(
  channels: readonly Float32Array[],
  sampleRate: number,
): { t20: number | null; t30: number | null; edt: number | null } {
  const n = channels[0]?.length ?? 0;
  const energy = new Float64Array(n);
  let peakAt = 0;
  let peak = 0;
  for (const x of channels) {
    for (let i = 0; i < n; i++) {
      const v = x[i]!;
      energy[i] = energy[i]! + v * v;
    }
  }
  for (let i = 0; i < n; i++) {
    if (energy[i]! > peak) {
      peak = energy[i]!;
      peakAt = i;
    }
  }
  const edc = new Float64Array(n - peakAt);
  let acc = 0;
  for (let i = n - 1; i >= peakAt; i--) {
    acc += energy[i]!;
    edc[i - peakAt] = acc;
  }
  const total = edc[0] ?? 0;
  const db = (i: number) => 10 * Math.log10(Math.max(edc[i]! / total, 1e-30));
  const fit = (from: number, to: number): number | null => {
    let sx = 0;
    let sy = 0;
    let sxx = 0;
    let sxy = 0;
    let count = 0;
    let reached = false;
    for (let i = 0; i < edc.length; i++) {
      const y = db(i);
      if (y > from) continue;
      if (y < to) {
        reached = true;
        break;
      }
      const t = i / sampleRate;
      sx += t;
      sy += y;
      sxx += t * t;
      sxy += t * y;
      count++;
    }
    if (!reached || count < 8) return null;
    const slope = (count * sxy - sx * sy) / (count * sxx - sx * sx);
    return slope < 0 ? -60 / slope : null;
  };
  return { t20: fit(-5, -25), t30: fit(-5, -35), edt: fit(0, -10) };
}

// ---------------------------------------------------------------------------
// Volume (LUFS integrado, ITU-R BS.1770-4)
// ---------------------------------------------------------------------------

export interface Biquad {
  b0: number;
  b1: number;
  b2: number;
  a1: number;
  a2: number;
}

/**
 * Filtros da ponderação K para qualquer taxa, pela mesma derivação do libebur128 (a 48 kHz
 * reproduz os coeficientes da tabela da BS.1770-4).
 */
function kWeightingFilters(sampleRate: number): [Biquad, Biquad] {
  // 1) prateleira de agudos (~+4 dB acima de ~1,7 kHz)
  const f0 = 1681.974450955533;
  const G = 3.999843853973347;
  const Q = 0.7071752369554196;
  let K = Math.tan((Math.PI * f0) / sampleRate);
  const Vh = Math.pow(10, G / 20);
  const Vb = Math.pow(Vh, 0.4996667741545416);
  let a0 = 1 + K / Q + K * K;
  const shelf: Biquad = {
    b0: (Vh + (Vb * K) / Q + K * K) / a0,
    b1: (2 * (K * K - Vh)) / a0,
    b2: (Vh - (Vb * K) / Q + K * K) / a0,
    a1: (2 * (K * K - 1)) / a0,
    a2: (1 - K / Q + K * K) / a0,
  };
  // 2) passa-altas (~38 Hz)
  const hpF0 = 38.13547087602444;
  const hpQ = 0.5003270373238773;
  K = Math.tan((Math.PI * hpF0) / sampleRate);
  a0 = 1 + K / hpQ + K * K;
  const highPass: Biquad = {
    b0: 1,
    b1: -2,
    b2: 1,
    a1: (2 * (K * K - 1)) / a0,
    a2: (1 - K / hpQ + K * K) / a0,
  };
  return [shelf, highPass];
}

/** Só para teste: os coeficientes usados a uma taxa. */
export function kWeightingCoefficients(sampleRate: number): { shelf: Biquad; highPass: Biquad } {
  const [shelf, highPass] = kWeightingFilters(sampleRate);
  return { shelf, highPass };
}

function applyBiquad(x: Float64Array, f: Biquad): Float64Array {
  const y = new Float64Array(x.length);
  let x1 = 0;
  let x2 = 0;
  let y1 = 0;
  let y2 = 0;
  for (let i = 0; i < x.length; i++) {
    const v = x[i]!;
    const out = f.b0 * v + f.b1 * x1 + f.b2 * x2 - f.a1 * y1 - f.a2 * y2;
    x2 = x1;
    x1 = v;
    y2 = y1;
    y1 = out;
    y[i] = out;
  }
  return y;
}

/**
 * Volume integrado em LUFS (BS.1770-4): ponderação K, blocos de 400 ms a cada 100 ms,
 * porta absoluta em -70 LUFS e relativa em -10 LU. Canais com peso 1 (estéreo).
 * Devolve -Infinity quando tudo fica abaixo da porta.
 */
export function integratedLoudness(channels: readonly Float32Array[], sampleRate: number): number {
  const [shelf, highPass] = kWeightingFilters(sampleRate);
  const filtered = channels.map((x) => {
    const d = new Float64Array(x.length);
    for (let i = 0; i < x.length; i++) d[i] = x[i]!;
    return applyBiquad(applyBiquad(d, shelf), highPass);
  });
  const block = Math.round(0.4 * sampleRate);
  const step = Math.round(0.1 * sampleRate);
  const n = filtered[0]?.length ?? 0;
  const powers: number[] = [];
  for (let start = 0; start + block <= n; start += step) {
    let z = 0;
    for (const y of filtered) {
      let s = 0;
      for (let i = start; i < start + block; i++) s += y[i]! * y[i]!;
      z += s / block;
    }
    powers.push(z);
  }
  const loud = (z: number) => -0.691 + 10 * Math.log10(z);
  const absGated = powers.filter((z) => z > 0 && loud(z) > -70);
  if (absGated.length === 0) return -Infinity;
  const mean = (a: number[]) => a.reduce((s, v) => s + v, 0) / a.length;
  const relGate = loud(mean(absGated)) - 10;
  const gated = absGated.filter((z) => loud(z) > relGate);
  return loud(mean(gated));
}

// ---------------------------------------------------------------------------
// Comparação amostra a amostra ("null test")
// ---------------------------------------------------------------------------

/**
 * Compara dois sinais: maior diferença por amostra e o resíduo (diferença) em dB relativo
 * ao sinal de referência. Compara só o trecho em comum e informa os dois tamanhos.
 */
export function nullTest(
  reference: readonly Float32Array[],
  test: readonly Float32Array[],
): { maxAbsDiff: number; residualDb: number; referenceFrames: number; testFrames: number } {
  let maxAbsDiff = 0;
  let diff2 = 0;
  let ref2 = 0;
  const channels = Math.min(reference.length, test.length);
  for (let c = 0; c < channels; c++) {
    const a = reference[c]!;
    const b = test[c]!;
    const n = Math.min(a.length, b.length);
    for (let i = 0; i < n; i++) {
      const d = a[i]! - b[i]!;
      const ad = Math.abs(d);
      if (ad > maxAbsDiff) maxAbsDiff = ad;
      diff2 += d * d;
      ref2 += a[i]! * a[i]!;
    }
  }
  return {
    maxAbsDiff,
    residualDb: diff2 === 0 ? -Infinity : 10 * Math.log10(diff2 / Math.max(ref2, 1e-30)),
    referenceFrames: reference[0]?.length ?? 0,
    testFrames: test[0]?.length ?? 0,
  };
}
