/**
 * Fila local de faixas do Arquivo Local (Etapa 5A.3).
 *
 * Tudo fica somente em memoria durante a sessao: os arquivos nunca saem do
 * aparelho e nada e gravado em disco. As funcoes sao puras para facilitar testes.
 */

export interface QueueItem {
  readonly id: string;
  readonly file: File;
  readonly loadFile?: () => Promise<File>;
  readonly author?: string;
  readonly thumbnailUrl?: string;
}

export function createLazyQueueItem(
  id: string,
  fileName: string,
  mimeType: string,
  loadFile: () => Promise<File>,
  metadata?: { readonly author?: string; readonly thumbnailUrl?: string },
): QueueItem {
  return {
    id,
    file: new File([], fileName, { type: mimeType || 'audio/mp4' }),
    loadFile,
    author: metadata?.author,
    thumbnailUrl: metadata?.thumbnailUrl,
  };
}

export async function resolveQueueItemFile(item: QueueItem): Promise<File> {
  if (item.loadFile) {
    return item.loadFile();
  }
  return item.file;
}

export interface PlaylistQueueState {
  readonly items: readonly QueueItem[];
  /** Indice da faixa carregada no player (-1 quando a fila esta vazia). */
  readonly currentIndex: number;
}

export const EMPTY_QUEUE: PlaylistQueueState = { items: [], currentIndex: -1 };

const AUDIO_EXTENSIONS = /\.(mp3|wav|flac|ogg|oga|m4a|aac|opus|webm)$/i;

export function isLikelyAudioFile(file: Pick<File, 'name' | 'type'>): boolean {
  if (typeof file.type === 'string' && file.type.startsWith('audio/')) {
    return true;
  }
  return AUDIO_EXTENSIONS.test(file.name);
}

let idCounter = 0;

function createQueueItemId(): string {
  idCounter += 1;
  return `faixa-${Date.now().toString(36)}-${idCounter}`;
}

export function createQueueItems(
  files: Iterable<File> | ArrayLike<File>,
  createId: () => string = createQueueItemId,
): QueueItem[] {
  const items: QueueItem[] = [];
  for (const file of Array.from(files)) {
    if (isLikelyAudioFile(file)) {
      items.push({ id: createId(), file });
    }
  }
  return items;
}

/** Substitui a fila inteira pelas novas faixas (comeca na primeira). */
export function replaceQueue(items: readonly QueueItem[]): PlaylistQueueState {
  return { items: [...items], currentIndex: items.length > 0 ? 0 : -1 };
}

/** Acrescenta faixas no fim da fila sem mudar a faixa atual. */
export function appendToQueue(
  state: PlaylistQueueState,
  items: readonly QueueItem[],
): PlaylistQueueState {
  if (items.length === 0) return state;
  const nextItems = [...state.items, ...items];
  return {
    items: nextItems,
    currentIndex: state.currentIndex >= 0 ? state.currentIndex : 0,
  };
}

export function hasNext(state: PlaylistQueueState): boolean {
  return state.currentIndex >= 0 && state.currentIndex < state.items.length - 1;
}

export function hasPrevious(state: PlaylistQueueState): boolean {
  return state.currentIndex > 0;
}

export function getCurrentItem(state: PlaylistQueueState): QueueItem | null {
  return state.items[state.currentIndex] ?? null;
}

export function selectIndex(
  state: PlaylistQueueState,
  index: number,
): PlaylistQueueState {
  if (!Number.isInteger(index) || index < 0 || index >= state.items.length) {
    return state;
  }
  return { ...state, currentIndex: index };
}

/** Move uma faixa uma posicao para cima (-1) ou para baixo (+1), mantendo a faixa atual. */
export function moveItem(
  state: PlaylistQueueState,
  index: number,
  direction: -1 | 1,
): PlaylistQueueState {
  const target = index + direction;
  if (index < 0 || index >= state.items.length || target < 0 || target >= state.items.length) {
    return state;
  }
  const nextItems = [...state.items];
  const moving = nextItems[index]!;
  nextItems[index] = nextItems[target]!;
  nextItems[target] = moving;

  let currentIndex = state.currentIndex;
  if (currentIndex === index) {
    currentIndex = target;
  } else if (currentIndex === target) {
    currentIndex = index;
  }
  return { items: nextItems, currentIndex };
}

/**
 * Remove uma faixa. Se for a faixa atual, a proxima assume o lugar
 * (ou a anterior, quando era a ultima).
 */
export function removeItem(state: PlaylistQueueState, index: number): PlaylistQueueState {
  if (index < 0 || index >= state.items.length) {
    return state;
  }
  const nextItems = state.items.filter((_, i) => i !== index);
  if (nextItems.length === 0) {
    return EMPTY_QUEUE;
  }
  let currentIndex = state.currentIndex;
  if (index < currentIndex) {
    currentIndex -= 1;
  } else if (index === currentIndex) {
    currentIndex = Math.min(currentIndex, nextItems.length - 1);
  }
  return { items: nextItems, currentIndex };
}
