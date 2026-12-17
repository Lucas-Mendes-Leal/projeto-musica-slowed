import { describe, expect, it } from 'vitest';
import {
  CROSSFADE_GUARD_CONFIG,
  LIMITER_CONFIG,
  PEAK_GUARD_CONFIG,
  compressorMakeupDb,
  createPeakGuardCurve,
  peakGuardValue,
} from '../../src/audio/peakGuard.js';

const db = (x: number) => 20 * Math.log10(Math.abs(x));
const lin = (d: number) => Math.pow(10, d / 20);

/** Mesma conta do WaveShaper do Chromium (interpolação linear na tabela). */
function shaper(curve: Float32Array, input: number): number {
  const v = (curve.length - 1) * 0.5 * (input + 1);
  if (v <= 0) return curve[0]!;
  if (v >= curve.length - 1) return curve[curve.length - 1]!;
  const k = Math.floor(v);
  const f = v - k;
  return (1 - f) * curve[k]! + f * curve[k + 1]!;
}

describe('trava de pico (pendência 18.P1)', () => {
  it('abaixo do joelho (-3 dBFS) o som passa idêntico', () => {
    const curve = createPeakGuardCurve();
    for (const x of [0, 1e-6, -0.001, 0.1, -0.3, 0.5, -0.6, lin(PEAK_GUARD_CONFIG.kneeDb - 0.01)]) {
      expect(peakGuardValue(x)).toBe(x);
      expect(Math.abs(shaper(curve, x / PEAK_GUARD_CONFIG.inputRange) - x)).toBeLessThan(1e-6);
    }
  });

  it('nunca passa do teto, nem com entrada muito alta', () => {
    for (const d of [-3, -1, 0, 3, 6, 12, 20]) {
      const y = peakGuardValue(lin(d));
      expect(db(y)).toBeLessThan(PEAK_GUARD_CONFIG.ceilingDb + 1e-9);
      expect(peakGuardValue(-lin(d))).toBe(-y);
    }
    const curve = createPeakGuardCurve();
    for (const v of curve) expect(Math.abs(v)).toBeLessThanOrEqual(lin(PEAK_GUARD_CONFIG.ceilingDb) + 1e-7);
  });

  it('é suave: sem degrau e nunca desce', () => {
    const curve = createPeakGuardCurve();
    for (let i = 1; i < curve.length; i++) expect(curve[i]!).toBeGreaterThanOrEqual(curve[i - 1]!);
    // logo acima do joelho quase não mexe (0,5 dB acima perde menos de 0,05 dB)
    const x = lin(PEAK_GUARD_CONFIG.kneeDb + 0.5);
    expect(db(x) - db(peakGuardValue(x))).toBeLessThan(0.05);
  });

  it('silêncio continua silêncio (sem desvio de zero)', () => {
    const curve = createPeakGuardCurve();
    expect(curve[(curve.length - 1) / 2]).toBe(0);
    expect(shaper(curve, 0)).toBe(0);
  });

  it('desfaz o ganho automático do compressor do Chromium (joelho 0: 0,6 × limiar × (1 − 1/razão))', () => {
    expect(LIMITER_CONFIG.knee).toBe(0);
    expect(compressorMakeupDb(-4, 20)).toBeCloseTo(2.28, 10);
    expect(compressorMakeupDb(0, 20)).toBeCloseTo(0, 10);
    expect(compressorMakeupDb()).toBeGreaterThan(0);
  });

  it('a trava do crossfade deixa uma faixa sozinha (até -1,5 dBFS) passar idêntica', () => {
    const curve = createPeakGuardCurve(CROSSFADE_GUARD_CONFIG.kneeDb, CROSSFADE_GUARD_CONFIG.ceilingDb);
    expect(CROSSFADE_GUARD_CONFIG.kneeDb).toBeGreaterThan(PEAK_GUARD_CONFIG.ceilingDb);
    for (const x of [0.2, -0.5, lin(PEAK_GUARD_CONFIG.ceilingDb), -lin(PEAK_GUARD_CONFIG.ceilingDb)]) {
      expect(Math.abs(shaper(curve, x / PEAK_GUARD_CONFIG.inputRange) - x)).toBeLessThan(1e-6);
    }
    expect(db(shaper(curve, 2 / PEAK_GUARD_CONFIG.inputRange))).toBeLessThan(CROSSFADE_GUARD_CONFIG.ceilingDb + 1e-6);
  });
});
