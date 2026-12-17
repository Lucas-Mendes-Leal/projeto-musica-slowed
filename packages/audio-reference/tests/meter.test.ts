import { describe, expect, it } from 'vitest';
import { generateSignal, truePeak, truePeakDb } from '../src/index.js';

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
