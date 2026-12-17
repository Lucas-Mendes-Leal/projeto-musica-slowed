import { describe, expect, it } from 'vitest';
import cmp from '../reference/webview-vs-web.json';

/**
 * N1.4: o WebView do celular é o piso do que dá para exigir do nativo (ADR 014). Se ele
 * diferir do Chrome do PC mais que um limite, aquele limite precisa abrir. Este teste
 * guarda a conclusão: nenhum limite precisa abrir.
 */
interface Diff {
  sameLength: boolean;
  maxAbsDiff: number;
  residualDb: number;
  truePeakDb: number;
  cents?: number;
  harmonicsDb?: number;
  lufs?: number;
  thirdOctaveDb?: number;
  rt60Percent?: number;
}

const renders = cmp.renders as unknown as Record<string, Diff>;

describe('WebView do celular × Chrome do PC (N1.4)', () => {
  it('compara a referência core inteira e todo resultado tem o mesmo tamanho', () => {
    expect(cmp.compared).toBe(554);
    expect(cmp.phone).toMatch(/WebView \d+\./);
    for (const [k, d] of Object.entries(renders)) expect(d.sameLength, k).toBe(true);
  });

  it('a diferença amostra a amostra fica abaixo do limite "Idêntico" (resíduo ≤ -80 dB)', () => {
    for (const [k, d] of Object.entries(renders)) expect(d.residualDb, k).toBeLessThanOrEqual(-80);
  });

  it('por amostra passa de 0,0001 só em poucos casos (fita, reverb grande, compressor segurando +12 dB), sempre < 0,002', () => {
    const over = Object.entries(renders).filter(([, d]) => d.maxAbsDiff > 1e-4);
    expect(over.length).toBeLessThanOrEqual(20); // 18 de 554 no Chrome 159 × WebView 159
    for (const [k, d] of Object.entries(renders)) expect(d.maxAbsDiff, k).toBeLessThan(0.002);
  });

  it('as medidas batem muito abaixo dos limites da ADR 014', () => {
    for (const [k, d] of Object.entries(renders)) {
      expect(Math.abs(d.cents ?? 0), k).toBeLessThan(0.01); // limite: 1 cent
      expect(Math.abs(d.lufs ?? 0), k).toBeLessThan(0.01); // limite: 0,5 LU
      expect(d.thirdOctaveDb ?? 0, k).toBeLessThan(0.05); // limite: 0,5 dB
      expect(Math.abs(d.rt60Percent ?? 0), k).toBeLessThan(0.5); // limite: 5%
      expect(Math.abs(d.truePeakDb), k).toBeLessThan(0.01);
      expect(d.harmonicsDb ?? 0, k).toBeLessThan(0.05); // limite: 1 dB
    }
  });
});
