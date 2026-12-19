import { describe, expect, it } from 'vitest';
import { ABX_DETECTED, ABX_ROUNDS, createAbxSession, guessChance, loopCut, scoreAbx, type AbxSide } from '../src/abx';

/** N4.8d: as regras do teste cego (ADR 014: 16 rodadas, 12 acertos, p < 0,05). */
describe('teste cego ABX (N4.8d)', () => {
  it('12 de 16 é o menor resultado com menos de 5 % de chance no palpite', () => {
    expect(ABX_ROUNDS).toBe(16);
    expect(guessChance(0, 16)).toBe(1);
    expect(guessChance(16, 16)).toBeCloseTo(1 / 65536, 12);
    expect(guessChance(ABX_DETECTED, ABX_ROUNDS)).toBeCloseTo(0.0384, 4);
    expect(guessChance(ABX_DETECTED - 1, ABX_ROUNDS)).toBeGreaterThan(0.05);
  });

  it('conta os acertos e diz quando a diferença foi percebida', () => {
    const session = createAbxSession(Math.random);
    const flip = (s: AbxSide): AbxSide => (s === 'A' ? 'B' : 'A');
    const withHits = (hits: number) => scoreAbx(session, session.x.map((s, i) => (i < hits ? s : flip(s))));
    expect(withHits(16)).toMatchObject({ correct: 16, detected: true });
    expect(withHits(12)).toMatchObject({ correct: 12, detected: true });
    expect(withHits(11)).toMatchObject({ correct: 11, detected: false });
    expect(withHits(0)).toMatchObject({ correct: 0, detected: false });
    expect(() => scoreAbx(session, ['A'])).toThrow();
  });

  it('sorteia o lado do nativo e cada rodada em separado', () => {
    const seq = [0.1, 0.9, 0.2, 0.7];
    expect(createAbxSession(() => seq.shift()!, 3)).toEqual({ nativeSide: 'A', x: ['B', 'A', 'B'] });
    let a = 0;
    let native = 0;
    for (let i = 0; i < 2000; i++) {
      const s = createAbxSession(Math.random);
      a += s.x.filter((v) => v === 'A').length;
      native += s.nativeSide === 'A' ? 1 : 0;
    }
    expect(a / 32000).toBeCloseTo(0.5, 1);
    expect(native / 2000).toBeCloseTo(0.5, 1);
  });

  it('corta o trecho no lugar certo, com as pontas em zero e o meio intacto', () => {
    const x = Float32Array.from({ length: 1000 }, (_, i) => i + 1);
    const [l, r] = loopCut([x, x.map((v) => -v)], 100, 200, 10);
    expect(l.length).toBe(200);
    expect(l[0]).toBe(0);
    expect(l[199]).toBeCloseTo(0, 9);
    expect(l[10]).toBe(111);
    expect(l[189]).toBe(290);
    expect(r[50]).toBe(-151);
    expect(x[100]).toBe(101); // o som original não muda
    expect(() => loopCut([x, x], 900, 200, 10)).toThrow();
  });
});
