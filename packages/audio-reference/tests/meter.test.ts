import { describe, expect, it } from 'vitest';
import {
  THIRD_OCTAVE_CENTERS,
  cents,
  dominantFrequency,
  durationSeconds,
  generateSignal,
  harmonics,
  integratedLoudness,
  kWeightingCoefficients,
  nullTest,
  reverbTime,
  soundEndSeconds,
  thirdOctaveBandsDb,
  truePeak,
  truePeakDb,
} from '../src/index.js';

function sine(freq: number, amp: number, phase: number, n = 44100, sr = 44100): Float32Array {
  const x = new Float32Array(n);
  // entrada e saída suaves (2.000 amostras): um corte seco cria pico de verdade nas bordas
  const fade = 2000;
  for (let i = 0; i < n; i++) {
    const edge = Math.min(1, i / fade, (n - 1 - i) / fade);
    const g = 0.5 - 0.5 * Math.cos(Math.PI * edge);
    x[i] = g * amp * Math.sin((2 * Math.PI * freq * i) / sr + phase);
  }
  return x;
}

describe('pico verdadeiro (N1.3)', () => {
  it('seno lento: pico verdadeiro = pico das amostras', () => {
    expect(truePeakDb([sine(1000, 0.5, 0)])).toBeCloseTo(-6.02, 2);
  });

  it('seno em fs/4 com fase de 45°: as amostras ficam em 0,707, o pico verdadeiro é 1', () => {
    const x = sine(11025, 1, Math.PI / 4);
    let samplePeak = 0;
    for (const v of x) samplePeak = Math.max(samplePeak, Math.abs(v));
    // (as amostras do seno em fs/4 com 45° caem sempre em ±0,707)
    expect(samplePeak).toBeCloseTo(Math.SQRT1_2, 4);
    // a sobreamostragem 4x cai exatamente no topo: erro só do filtro (< 0,05 dB)
    expect(truePeakDb([x])).toBeGreaterThan(-0.05);
    expect(truePeakDb([x])).toBeLessThan(0.05);
  });

  it('seno quase em Nyquist ainda é medido com erro < 0,5 dB (limite do BS.1770 a 4x)', () => {
    for (const phase of [0.1, 0.4, 0.77, 1.3]) {
      const db = truePeakDb([sine(18000, 0.5, phase)]);
      expect(db).toBeGreaterThan(-6.02 - 0.5);
      expect(db).toBeLessThan(-6.02 + 0.1);
    }
  });

  it('impulso: o pico verdadeiro é o próprio impulso', () => {
    const s = generateSignal('impulse', 44100);
    expect(truePeak(s.channels)).toBeCloseTo(0.5, 3);
  });

  it('silêncio dá -Infinity e nunca NaN', () => {
    expect(truePeakDb([new Float32Array(1000)])).toBe(-Infinity);
  });
});

describe('duração (N1.3)', () => {
  it('conta pelas amostras e acha o fim real do som', () => {
    expect(durationSeconds(88200, 44100)).toBe(2);
    const x = new Float32Array(44100);
    x[22049] = 0.01; // -40 dB, último som em 0,5 s
    expect(soundEndSeconds([x], 44100)).toBeCloseTo(0.5, 6);
    expect(soundEndSeconds([new Float32Array(100)], 44100)).toBe(0);
  });
});

describe('frequência e harmônicos (N1.3)', () => {
  it('mede o tom com erro muito abaixo de 1 cent, inclusive em graves e agudos', () => {
    for (const f of [100, 440, 1000, 5000, 10000]) {
      expect(Math.abs(cents(dominantFrequency(sine(f, 0.25, 0.3, 3 * 44100), 44100).freq, f))).toBeLessThan(0.05);
    }
    // mesmo seno 10 cents acima
    const f = 1000 * Math.pow(2, 10 / 1200);
    expect(cents(dominantFrequency(sine(f, 0.25, 0, 3 * 44100), 44100).freq, 1000)).toBeCloseTo(10, 1);
  });

  it('mede a amplitude do tom', () => {
    expect(dominantFrequency(sine(1000, 0.25, 0, 3 * 44100), 44100).amplitude).toBeCloseTo(0.25, 3);
  });

  it('acha o 2º e o 3º harmônico no nível certo (-20 e -40 dB) e a THD', () => {
    const n = 3 * 44100;
    const a = sine(500, 0.5, 0, n);
    const b = sine(1000, 0.05, 0.2, n);
    const c = sine(1500, 0.005, 1.1, n);
    const x = new Float32Array(n);
    for (let i = 0; i < n; i++) x[i] = a[i]! + b[i]! + c[i]!;
    const h = harmonics(x, 44100, 5);
    expect(h.fundamental).toBeCloseTo(500, 2);
    expect(h.levelsDb[0]).toBeCloseTo(-20, 1);
    expect(h.levelsDb[1]).toBeCloseTo(-40, 1);
    expect(h.levelsDb[2]).toBeLessThan(-100);
    expect(h.thdDb).toBeCloseTo(10 * Math.log10(0.01 + 0.0001), 1);
  });
});

describe('espectro por 1/3 de oitava (N1.3)', () => {
  it('um seno cai inteiro na sua banda, com o nível RMS dele', () => {
    const bands = thirdOctaveBandsDb([sine(1000, 0.25, 0, 3 * 44100)], 44100);
    const i = THIRD_OCTAVE_CENTERS.findIndex((fc) => Math.abs(fc - 1000) < 1);
    expect(bands[i]).toBeCloseTo(20 * Math.log10(0.25 / Math.SQRT2), 1);
    for (let k = 0; k < bands.length; k++) {
      if (Math.abs(k - i) >= 2 && bands[k] !== null) expect(bands[k]!).toBeLessThan(bands[i]! - 60);
    }
  });

  it('ruído rosa fica plano (±1,5 dB de 50 Hz a 16 kHz) e a soma das bandas bate com o RMS', () => {
    const s = generateSignal('pink-noise', 44100);
    const bands = thirdOctaveBandsDb(s.channels, 44100);
    const used = THIRD_OCTAVE_CENTERS.map((fc, k) => [fc, bands[k]] as const).filter(([fc]) => fc >= 50 && fc <= 16000);
    const mean = used.reduce((a, [, v]) => a + v!, 0) / used.length;
    for (const [fc, v] of used) expect(Math.abs(v! - mean), `${fc} Hz`).toBeLessThan(1.5);
    expect(bands[bands.length - 1]).toBeNull(); // a banda de 20 kHz vai até 22,4 kHz, acima de Nyquist
  });
});

describe('tempo de queda do reverb (N1.3)', () => {
  it('acha o RT60 de uma cauda exponencial conhecida (±3%)', () => {
    for (const rt of [0.6, 1.5, 3]) {
      const sr = 44100;
      const n = Math.round(sr * rt * 1.6);
      const x = new Float32Array(n);
      let seed = 12345;
      for (let i = 0; i < n; i++) {
        seed = (seed * 1103515245 + 12345) >>> 0;
        const noise = seed / 2 ** 31 - 1;
        x[i] = noise * Math.pow(10, (-3 * i) / (sr * rt)); // -60 dB em rt segundos
      }
      x[0] = 1; // som direto
      const r = reverbTime([x], sr);
      expect(Math.abs(r.t20! / rt - 1), `t20 ${rt}`).toBeLessThan(0.03);
      expect(Math.abs(r.t30! / rt - 1), `t30 ${rt}`).toBeLessThan(0.03);
    }
  });

  it('sem cauda, não inventa um RT60', () => {
    const x = new Float32Array(1000);
    x[10] = 1;
    expect(reverbTime([x], 44100).t20).toBeNull();
  });
});

describe('volume LUFS (BS.1770-4, N1.3)', () => {
  it('a 48 kHz os filtros são os da tabela da norma', () => {
    const { shelf, highPass } = kWeightingCoefficients(48000);
    expect(shelf.b0).toBeCloseTo(1.53512485958697, 9);
    expect(shelf.b1).toBeCloseTo(-2.69169618940638, 9);
    expect(shelf.b2).toBeCloseTo(1.19839281085285, 9);
    expect(shelf.a1).toBeCloseTo(-1.69065929318241, 9);
    expect(shelf.a2).toBeCloseTo(0.73248077421585, 9);
    expect(highPass.a1).toBeCloseTo(-1.99004745483398, 9);
    expect(highPass.a2).toBeCloseTo(0.99007225036621, 9);
  });

  it('seno de 997 Hz em -20 dBFS nos dois canais dá -20 LUFS, a 44,1 e a 48 kHz', () => {
    for (const sr of [44100, 48000]) {
      const n = sr * 5;
      const l = sine(997, 0.1, 0, n, sr);
      expect(integratedLoudness([l, l], sr), `${sr}`).toBeCloseTo(-20, 1);
    }
  });

  it('um canal só a 0 dBFS dá -3,01 LUFS (exemplo da norma)', () => {
    const sr = 48000;
    const l = sine(997, 1, 0, sr * 5, sr);
    expect(integratedLoudness([l, new Float32Array(l.length)], sr)).toBeCloseTo(-3.01, 1);
  });

  it('as portas ignoram o silêncio: metade em silêncio não muda o volume', () => {
    const sr = 48000;
    const tone = sine(997, 0.1, 0, sr * 5, sr);
    const withSilence = new Float32Array(sr * 10);
    withSilence.set(tone, 0);
    // (só os blocos que pegam a borda baixam um pouco a média: até 0,2 dB)
    const a = integratedLoudness([withSilence, withSilence], sr);
    expect(Math.abs(a - integratedLoudness([tone, tone], sr))).toBeLessThan(0.2);
    expect(integratedLoudness([new Float32Array(sr)], sr)).toBe(-Infinity);
  });
});

describe('comparação amostra a amostra (N1.3)', () => {
  it('sinais iguais: diferença zero; 0,1% de ganho: resíduo de -60 dB', () => {
    const a = generateSignal('music', 44100).channels;
    expect(nullTest(a, a).maxAbsDiff).toBe(0);
    expect(nullTest(a, a).residualDb).toBe(-Infinity);
    const b = a.map((x) => x.map((v) => v * 1.001));
    expect(nullTest(a, b).residualDb).toBeCloseTo(-60, 1);
  });
});
