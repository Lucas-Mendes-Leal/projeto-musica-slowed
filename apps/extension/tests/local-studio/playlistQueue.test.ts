import { describe, expect, it, vi } from 'vitest';
import {
  EMPTY_QUEUE,
  appendToQueue,
  createLazyQueueItem,
  createQueueItems,
  getCurrentItem,
  hasNext,
  hasPrevious,
  isLikelyAudioFile,
  moveItem,
  removeItem,
  replaceQueue,
  resolveQueueItemFile,
  selectIndex,
} from '../../src/local-studio/playlistQueue';

function makeFile(name: string, type = 'audio/mpeg'): File {
  return new File(['x'], name, { type });
}

function sequentialIds() {
  let n = 0;
  return () => `id-${++n}`;
}

describe('playlistQueue', () => {
  it('reconhece arquivos de audio por tipo ou extensao e ignora o resto', () => {
    expect(isLikelyAudioFile(makeFile('a.mp3'))).toBe(true);
    expect(isLikelyAudioFile(makeFile('b.flac', ''))).toBe(true);
    expect(isLikelyAudioFile(makeFile('c.bin', 'audio/x-custom'))).toBe(true);
    expect(isLikelyAudioFile(makeFile('notas.txt', 'text/plain'))).toBe(false);

    const items = createQueueItems(
      [makeFile('1.mp3'), makeFile('capa.png', 'image/png'), makeFile('2.wav', 'audio/wav')],
      sequentialIds(),
    );
    expect(items.map((i) => i.file.name)).toEqual(['1.mp3', '2.wav']);
    expect(items.map((i) => i.id)).toEqual(['id-1', 'id-2']);
  });

  it('monta, acrescenta e navega pela fila sem perder a faixa atual', () => {
    const ids = sequentialIds();
    let queue = replaceQueue(createQueueItems([makeFile('1.mp3'), makeFile('2.mp3')], ids));
    expect(queue.currentIndex).toBe(0);
    expect(hasPrevious(queue)).toBe(false);
    expect(hasNext(queue)).toBe(true);

    queue = selectIndex(queue, 1);
    expect(getCurrentItem(queue)?.file.name).toBe('2.mp3');
    expect(hasNext(queue)).toBe(false);

    queue = appendToQueue(queue, createQueueItems([makeFile('3.mp3')], ids));
    expect(queue.items).toHaveLength(3);
    expect(queue.currentIndex).toBe(1);
    expect(hasNext(queue)).toBe(true);

    // Indices invalidos nao mudam nada
    expect(selectIndex(queue, 7)).toBe(queue);
    expect(selectIndex(queue, -1)).toBe(queue);
    expect(replaceQueue([])).toEqual(EMPTY_QUEUE);
  });

  it('reordena acompanhando a faixa atual e remove ajustando o indice', () => {
    const ids = sequentialIds();
    let queue = replaceQueue(
      createQueueItems([makeFile('1.mp3'), makeFile('2.mp3'), makeFile('3.mp3')], ids),
    );
    queue = selectIndex(queue, 1);

    queue = moveItem(queue, 1, -1);
    expect(queue.items.map((i) => i.file.name)).toEqual(['2.mp3', '1.mp3', '3.mp3']);
    expect(getCurrentItem(queue)?.file.name).toBe('2.mp3');

    queue = moveItem(queue, 2, -1);
    expect(queue.items.map((i) => i.file.name)).toEqual(['2.mp3', '3.mp3', '1.mp3']);
    expect(getCurrentItem(queue)?.file.name).toBe('2.mp3');
    expect(moveItem(queue, 0, -1)).toBe(queue);

    queue = selectIndex(queue, 2);
    queue = removeItem(queue, 0);
    expect(queue.items.map((i) => i.file.name)).toEqual(['3.mp3', '1.mp3']);
    expect(getCurrentItem(queue)?.file.name).toBe('1.mp3');

    queue = removeItem(queue, 1);
    expect(getCurrentItem(queue)?.file.name).toBe('3.mp3');
    expect(removeItem(queue, 0)).toEqual(EMPTY_QUEUE);
  });

  it('resolve itens preguicosos (lazy) da Minha Playlist sob demanda', async () => {
    const realFile = makeFile('baixada.m4a', 'audio/mp4');
    const loader = vi.fn(async () => realFile);
    const lazyItem = createLazyQueueItem('yt-1', 'baixada.m4a', 'audio/mp4', loader);

    expect(lazyItem.file.name).toBe('baixada.m4a');
    expect(loader).not.toHaveBeenCalled();

    const resolved = await resolveQueueItemFile(lazyItem);
    expect(loader).toHaveBeenCalledTimes(1);
    expect(resolved).toBe(realFile);

    const directItem = createQueueItems([makeFile('direta.mp3')], sequentialIds())[0]!;
    expect((await resolveQueueItemFile(directItem)).name).toBe('direta.mp3');
  });
});
