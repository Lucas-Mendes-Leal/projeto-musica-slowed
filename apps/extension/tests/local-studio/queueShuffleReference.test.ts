/**
 * N5.1a: casos do aleatório da fila (`playlistQueue.ts`) para o app nativo conferir (`QueueShuffleParityTest` em
 * apps/android/nativo). O teste refaz tudo com o código real e compara com
 * `packages/audio-reference/reference/queue-shuffle.json` (para regravar: `npx vitest run queueShuffleReference -u`).
 */
import { expect, it } from 'vitest';
import {
  appendToQueue, moveItem, removeItem, replaceQueue, selectIndex, shuffleQueue, unshuffleQueue, isQueueShuffled,
  type PlaylistQueueState, type QueueItem,
} from '../../src/local-studio/playlistQueue';

type Op =
  | { op: 'shuffle'; random: number[] }
  | { op: 'restore' }
  | { op: 'append' | 'replace'; ids: string[] }
  | { op: 'move'; at: number; direction: -1 | 1 }
  | { op: 'remove' | 'select'; at: number };

const file = new File([], 'a.mp3');
const item = (id: string): QueueItem => ({ id, file });

function apply(state: PlaylistQueueState, op: Op): PlaylistQueueState {
  switch (op.op) {
    case 'shuffle': {
      let i = 0;
      return shuffleQueue(state, { rng: () => op.random[i++]! });
    }
    case 'restore': return unshuffleQueue(state);
    case 'append': return appendToQueue(state, op.ids.map(item));
    case 'replace': return replaceQueue(op.ids.map(item));
    case 'move': return moveItem(state, op.at, op.direction);
    case 'remove': return removeItem(state, op.at);
    case 'select': return selectIndex(state, op.at);
  }
}

it('gera os casos do aleatório para o app nativo', async () => {
  let seed = 20261219;
  const rnd = () => (seed = (Math.imul(seed, 1103515245) + 12345) & 0x7fffffff) / 0x80000000;
  const int = (n: number) => Math.floor(rnd() * n);
  let nextId = 0;
  const ids = (n: number) => Array.from({ length: n }, () => `m${nextId++}`);
  const cases = Array.from({ length: 80 }, () => {
    let state: PlaylistQueueState = replaceQueue(ids(1 + int(9)).map(item));
    const start = state.items.map((x) => x.id);
    const steps = Array.from({ length: 12 }, () => {
      const n = state.items.length;
      const kind = int(12);
      const op: Op =
        n === 0 || kind === 11 ? { op: 'replace', ids: ids(1 + int(6)) }
        : kind < 3 ? { op: 'shuffle', random: Array.from({ length: n }, () => Math.round(rnd() * 1e6) / 1e6) }
        : kind < 5 ? { op: 'restore' }
        : kind < 6 ? { op: 'append', ids: ids(1 + int(3)) }
        : kind < 8 ? { op: 'move', at: int(n), direction: rnd() < 0.5 ? -1 : 1 }
        : kind < 9 ? { op: 'remove', at: int(n) }
        : { op: 'select', at: int(n) };
      state = apply(state, op);
      return { ...op, items: state.items.map((x) => x.id), index: state.currentIndex, shuffled: isQueueShuffled(state) };
    });
    return { start, steps };
  });
  const all = cases.flatMap((c) => c.steps);
  expect(all.filter((s) => s.shuffled).length).toBeGreaterThan(200);
  const lines = cases.map((c) => JSON.stringify(c)).join(',\n');
  await expect(`{"cases":[\n${lines}\n]}\n`).toMatchFileSnapshot('../../../../packages/audio-reference/reference/queue-shuffle.json');
});
