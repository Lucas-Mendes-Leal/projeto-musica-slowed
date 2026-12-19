/**
 * N4.8d: as regras do teste cego ABX (ADR 014). A e B são os dois motores, sorteados no começo; em cada rodada
 * X é um dos dois, sorteado de novo. Sem ouvir diferença, a pessoa acerta metade; 12 ou mais de 16 por sorte
 * só acontece em 3,8 % das vezes.
 */
import type { StereoChannels } from './signals.js';

export const ABX_ROUNDS = 16;
export const ABX_DETECTED = 12;

export type AbxSide = 'A' | 'B';

export interface AbxSession {
  /** Qual dos lados é o app nativo (só mostrado no fim). */
  readonly nativeSide: AbxSide;
  /** O X de cada rodada. */
  readonly x: readonly AbxSide[];
}

export interface AbxScore {
  readonly correct: number;
  readonly rounds: number;
  /** Chance de acertar isso ou mais só no palpite. */
  readonly chance: number;
  /** 12 ou mais de 16: a diferença foi percebida. */
  readonly detected: boolean;
}

/** Um sorteio por rodada, sem equilibrar A e B: assim um acerto não ajuda a adivinhar os próximos. */
export function createAbxSession(random: () => number, rounds = ABX_ROUNDS): AbxSession {
  const side = (): AbxSide => (random() < 0.5 ? 'A' : 'B');
  return { nativeSide: side(), x: Array.from({ length: rounds }, side) };
}

/** Chance de `correct` acertos ou mais em `rounds` rodadas de cara ou coroa. */
export function guessChance(correct: number, rounds: number): number {
  let ways = 1;
  let sum = 0;
  for (let k = 0; k <= rounds; k++) {
    if (k >= correct) sum += ways;
    ways = (ways * (rounds - k)) / (k + 1);
  }
  return sum / 2 ** rounds;
}

export function scoreAbx(session: AbxSession, answers: readonly AbxSide[]): AbxScore {
  if (answers.length !== session.x.length) throw new Error(`${answers.length} respostas para ${session.x.length} rodadas`);
  const correct = answers.filter((a, i) => a === session.x[i]).length;
  return { correct, rounds: answers.length, chance: guessChance(correct, answers.length), detected: correct >= ABX_DETECTED };
}

/** Um trecho para tocar em repetição, com a ponta suavizada (sem estalo na emenda). */
export function loopCut(channels: StereoChannels, start: number, length: number, fadeFrames: number): StereoChannels {
  if (start < 0 || start + length > channels[0].length) throw new Error('o trecho passa do fim do som');
  const cut = (x: Float32Array): Float32Array<ArrayBuffer> => {
    const y = new Float32Array(length);
    y.set(x.subarray(start, start + length));
    for (let i = 0; i < fadeFrames; i++) {
      const g = i / fadeFrames;
      y[i] = (y[i] ?? 0) * g;
      y[length - 1 - i] = (y[length - 1 - i] ?? 0) * g;
    }
    return y;
  };
  return [cut(channels[0]), cut(channels[1])];
}
