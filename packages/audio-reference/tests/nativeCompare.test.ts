import { describe, expect, it } from 'vitest';
import cmp from '../reference/native-vs-web.json';

/**
 * N4.8a: a cadeia inteira do motor nativo (C++, no PC) contra a referência web da N1. Guarda as conclusões
 * de `reference/native-vs-web.json` (regravado por `npm run reference:native`). As medidas são da parte com
 * música: quando a fonte acaba, o Chrome joga fora o som que ainda estava dentro dos efeitos, e o degrau
 * mexe no pico verdadeiro, nos harmônicos e no espectro; a cauda é conferida pelas gravações do Chrome com
 * silêncio no fim (`paddedResidualDb`).
 */
interface Diff {
  sameLength: boolean;
  invalidSamples: number;
  samplePeakDb: number;
  truePeakDb: number;
  rmsDb: number;
  residualDb?: number;
  peakResidualDb?: number;
  paddedResidualDb?: number;
  truePeakMusicDb?: number;
  cents?: number;
  harmonicsDb?: number;
  lufs?: number;
  thirdOctaveDb?: number;
  rt60Percent?: number;
}

const renders = cmp.renders as unknown as Record<string, Diff>;
const withWav = Object.entries(renders).filter(([, d]) => d.residualDb !== undefined);
const pairs = Object.entries(renders).filter(([, d]) => d.residualDb === undefined);
/** Só o Cassete usa a fita (wow/flutter): o próprio Chrome erra o atraso que oscila em -60 dB (N4.6b). */
const tape = (k: string) => k.includes('cassette');
/** Chuva e tempestade: o loop fica em 16 bits no motor (metade da memória). */
const rain = (k: string) => /rain|storm/.test(k);

describe('motor nativo × motor web, cadeia inteira (N4.8a)', () => {
  it('as 1166 gravações, todas com o mesmo tamanho e sem amostra inválida', () => {
    expect(cmp.compared).toBe(1166);
    expect(withWav.length).toBe(554);
    expect(pairs.length).toBe(612);
    expect(cmp.allSameLength).toBe(true);
    expect(cmp.allValid).toBe(true);
  });

  it('durante a música, as medidas batem muito abaixo dos limites da ADR 014', () => {
    for (const [k, d] of withWav) {
      expect(Math.abs(d.cents ?? 0), k).toBeLessThan(0.01); // limite: 1 cent
      expect(Math.abs(d.lufs ?? 0), k).toBeLessThan(0.01); // limite: 0,5 LU
      expect(d.thirdOctaveDb ?? 0, k).toBeLessThan(0.05); // limite: 0,5 dB
      expect(Math.abs(d.rt60Percent ?? 0), k).toBeLessThan(0.5); // limite: 5%
      expect(d.harmonicsDb ?? 0, k).toBeLessThan(0.05); // limite: 1 dB
      expect(Math.abs(d.truePeakMusicDb ?? 0), k).toBeLessThan(0.01);
    }
  });

  it('amostra a amostra: "Idêntico" (≤ -80 dB) fora da fita e da chuva em sinais quase mudos', () => {
    for (const [k, d] of withWav) {
      const residual = tape(k) ? -30 : rain(k) ? -74 : -80;
      const peak = tape(k) || rain(k) ? -50 : -60;
      expect(d.residualDb!, k).toBeLessThanOrEqual(residual);
      expect(d.peakResidualDb!, k).toBeLessThanOrEqual(peak);
    }
    // a chuva sobre o impulso: a energia do sinal é quase só a da chuva; o pico da diferença fica perto de -105 dB
    for (const [k, d] of withWav.filter(([k]) => rain(k) && !tape(k) && k.includes('impulse'))) {
      expect(d.peakResidualDb!, k).toBeLessThanOrEqual(-100);
    }
  });

  it('a cauda, com a fonte tocando silêncio no Chrome, também bate', () => {
    const padded = withWav.filter(([, d]) => d.paddedResidualDb !== undefined);
    expect(padded.length).toBe(38);
    for (const [k, d] of padded) expect(d.paddedResidualDb!, k).toBeLessThanOrEqual(tape(k) ? -55 : -85);
  });

  it('as misturas de 2 ambientes: mesmo pico e volume; pico verdadeiro nunca acima do Chrome', () => {
    for (const [k, d] of pairs) {
      expect(Math.abs(d.samplePeakDb), k).toBeLessThanOrEqual(0.05);
      expect(d.rmsDb, k).toBeLessThanOrEqual(0.05);
      // abaixo só quando o Chrome corta o fim (o degrau passa entre as amostras); nunca acima
      expect(d.truePeakDb, k).toBeLessThanOrEqual(0.05);
      expect(d.truePeakDb, k).toBeGreaterThan(-1.5);
    }
  });
});
