import { describe, expect, it } from 'vitest';
import cmp from '../reference/device-vs-pc.json';
import web from '../reference/web-full.json';

/**
 * N4.8b: a cadeia inteira do motor nativo no celular (ARM) contra a mesma cadeia no PC. Guarda as conclusões
 * de `reference/device-vs-pc.json` (regravado por `scripts/compare-device.mjs`, com o celular no cabo).
 */
interface Diff {
  peakDb: number | null;
  energyDb: number | null;
  maxAbsDiff: number;
  invalid?: number;
  jump?: { frame: number; ms: number };
}

const renders = cmp.renders as unknown as Record<string, Diff>;
const all = Object.entries(renders);
const smooth = all.filter(([, d]) => !d.jump);
/** O limitador decide a cada 32 quadros se aperta ou solta; num empate, o último bit escolhe o lado. */
const jumps = all.filter(([, d]) => d.jump);

describe('motor nativo no celular × no PC (N4.8b)', () => {
  it('as 1166 gravações da N1, sem amostra inválida', () => {
    expect(Object.keys(renders).sort()).toEqual(Object.keys(web.renders).sort());
    expect(all.filter(([, d]) => d.invalid)).toEqual([]);
  });

  it('com música, a energia da diferença fica abaixo de -120 dB', () => {
    const music = smooth.filter(([k]) => /\/(music|music-hot|drums|pink-noise|chord)$/.test(k));
    expect(music.length).toBeGreaterThan(800);
    for (const [k, d] of music) expect(d.energyDb ?? -999, k).toBeLessThanOrEqual(-120);
  });

  it('a diferença é só arredondamento, também nos sons quase mudos', () => {
    for (const [k, d] of smooth) {
      expect(d.maxAbsDiff, k).toBeLessThanOrEqual(4e-6); // -108 dBFS, um oitavo de um passo de 16 bits
      // impulsos e tons abafados: a saída é tão baixa que o dB relativo sobe, mas o erro é o último bit do float
      if ((d.energyDb ?? -999) > -120) expect(d.maxAbsDiff, k).toBeLessThanOrEqual(5e-7); // -126 dBFS
    }
  });

  it('os desempates do limitador são raros, curtos e inaudíveis', () => {
    expect(jumps.length).toBeLessThanOrEqual(5);
    for (const [k, d] of jumps) {
      expect(d.energyDb!, k).toBeLessThanOrEqual(-80);
      expect(d.peakDb!, k).toBeLessThanOrEqual(-50);
      expect(d.jump!.ms, k).toBeLessThanOrEqual(50);
    }
  });
});
