/**
 * Medidas de som compartilhadas pelos testes de equivalência (Fase 18).
 * Começa pelo pico verdadeiro (o pico "entre as amostras", que é o que o conversor do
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
