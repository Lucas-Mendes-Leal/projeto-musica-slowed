import { describe, expect, it } from 'vitest';
import stress from '../reference/true-peak-stress.json';
import settings from '../reference/native-vs-web.json';

/**
 * N4.8c: o pico verdadeiro do motor nativo com sons agressivos, em todas as combinações de efeito. Guarda as
 * conclusões de `reference/true-peak-stress.json` (regravado por `scripts/true-peak-stress.mjs`).
 */
const real = stress.signals.filter((s) => s.real);

describe('pico verdadeiro com sons agressivos (N4.8c)', () => {
  it('cobre todas as combinações de efeito da N1', () => {
    const combos = new Set(
      Object.keys(settings.renders).filter((k) => k.startsWith('44100/') && k.endsWith('/music') && k.split('/')[1] !== 'normal'),
    );
    expect(stress.combinations).toBe(combos.size);
    expect(stress.limitDbtp).toBe(-1);
  });

  it('os sons "reais" chegam a 0 dBFS e não passam (o máximo de um arquivo)', () => {
    expect(real.length).toBeGreaterThanOrEqual(5);
    for (const s of real) expect(s.input.samplePeakDb, s.id).toBeCloseTo(0, 3);
    for (const s of stress.signals.filter((x) => !x.real)) expect(s.input.samplePeakDb, s.id).toBeGreaterThan(6);
  });

  it('as amostras nunca passam do teto da trava (-1,5 dBFS)', () => {
    for (const s of stress.signals) {
      expect(s.web.worstSampleDbfs, s.id).toBeLessThanOrEqual(-1.49);
      expect(s.guard.worstSampleDbfs, s.id).toBeLessThanOrEqual(-1.49);
    }
  });

  it('com a trava extra, nenhuma combinação passa de -1 dBTP, nem com os sons acima do máximo (ADR 014, segurança)', () => {
    for (const s of stress.signals) {
      expect(s.guard.over, s.id).toBe(0);
      expect(s.guard.worstDbtp, s.id).toBeLessThanOrEqual(-1);
    }
  });

  it('a medição enxerga o problema: sem a trava extra, como no motor web, há combinações acima de -1 e de 0 dBTP', () => {
    expect(real.reduce((n, s) => n + s.web.over, 0)).toBeGreaterThan(0);
    expect(real.some((s) => s.web.overZero > 0)).toBe(true);
  });

  it('no volume máximo do arquivo, sem esmagar, nem o motor web passa de -1 dBTP', () => {
    expect(stress.signals.find((s) => s.id === 'drums-0')!.web.over).toBe(0);
  });
});
