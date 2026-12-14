/**
 * Fila local de faixas do Arquivo Local (Etapa 5A.3).
 *
 * Tudo fica somente em memoria durante a sessao: os arquivos nunca saem do
 * aparelho e nada e gravado em disco. As funcoes sao puras para facilitar testes.
 */

export interface QueueItem {
  readonly id: string;
  readonly file: File;
  readonly loadFile?: (signal?: AbortSignal) => Promise<File>;
  readonly trackId?: string;
  readonly author?: string;
  readonly thumbnailUrl?: string;
  readonly videoId?: string;
}

export function createLazyQueueItem(
  id: string,
  fileName: string,
  mimeType: string,
  loadFile: (signal?: AbortSignal) => Promise<File>,
  metadata?: {
    readonly trackId?: string;
    readonly author?: string;
    readonly thumbnailUrl?: string;
    readonly videoId?: string;
  },
): QueueItem {
  return {
    id,
    file: new File([], fileName, { type: mimeType || 'audio/mp4' }),
    loadFile,
    ...(metadata?.trackId ? { trackId: metadata.trackId } : {}),
    author: metadata?.author,
    thumbnailUrl: metadata?.thumbnailUrl,
    ...(metadata?.videoId ? { videoId: metadata.videoId } : {}),
  };
}

export async function resolveQueueItemFile(
  item: QueueItem,
  signal?: AbortSignal,
): Promise<File> {
  if (item.loadFile) {
    return item.loadFile(signal);
  }
  return item.file;
}

export interface PlaylistQueueState {
  readonly items: readonly QueueItem[];
  /** Indice da faixa carregada no player (-1 quando a fila esta vazia). */
  readonly currentIndex: number;
  /** Ordem original guardada enquanto o modo aleatório estiver ligado. */
  readonly originalOrder?: readonly QueueItem[];
}

export interface ShuffleQueueOptions {
  /** Mantém a faixa atual em primeiro lugar ao ligar o aleatório no meio da fila. */
  readonly keepCurrentFirst?: boolean;
  readonly rng?: () => number;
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
  const next: PlaylistQueueState = {
    items: nextItems,
    currentIndex: state.currentIndex >= 0 ? state.currentIndex : 0,
  };
  return state.originalOrder !== undefined
    ? { ...next, originalOrder: [...state.originalOrder, ...items] }
    : next;
}

export function isQueueShuffled(state: PlaylistQueueState): boolean {
  return Array.isArray(state.originalOrder) && state.originalOrder.length > 0;
}

function fisherYatesShuffle<T>(list: readonly T[], rng: () => number): T[] {
  const copy = [...list];
  for (let i = copy.length - 1; i > 0; i -= 1) {
    const raw = rng();
    const normalized = Number.isFinite(raw) ? Math.min(0.999999999, Math.max(0, raw)) : 0;
    const j = Math.floor(normalized * (i + 1));
    const tmp = copy[i]!;
    copy[i] = copy[j]!;
    copy[j] = tmp;
  }
  return copy;
}

/** Embaralha a fila sem repetir faixas até a lista terminar; preserva a ordem original. */
export function shuffleQueue(
  state: PlaylistQueueState,
  options: ShuffleQueueOptions = {},
): PlaylistQueueState {
  const { keepCurrentFirst = true, rng = Math.random } = options;
  if (state.items.length === 0) return EMPTY_QUEUE;

  const baseOriginal = state.originalOrder ?? [...state.items];
  if (
    keepCurrentFirst &&
    state.currentIndex >= 0 &&
    state.currentIndex < state.items.length
  ) {
    const current = state.items[state.currentIndex]!;
    const rest = state.items.filter((_, index) => index !== state.currentIndex);
    return {
      items: [current, ...fisherYatesShuffle(rest, rng)],
      currentIndex: 0,
      originalOrder: baseOriginal,
    };
  }

  return {
    items: fisherYatesShuffle(state.items, rng),
    currentIndex: 0,
    originalOrder: baseOriginal,
  };
}

/** Restaura a ordem original da fila sem interromper nem perder a faixa atual. */
export function unshuffleQueue(state: PlaylistQueueState): PlaylistQueueState {
  if (!isQueueShuffled(state)) return state;

  const current = getCurrentItem(state);
  const activeById = new Map(state.items.map((item) => [item.id, item]));
  const originalIds = new Set<string>();
  const restored: QueueItem[] = [];

  for (const originalItem of state.originalOrder!) {
    const liveItem = activeById.get(originalItem.id);
    if (liveItem && !originalIds.has(liveItem.id)) {
      originalIds.add(liveItem.id);
      restored.push(liveItem);
    }
  }
  for (const item of state.items) {
    if (!originalIds.has(item.id)) {
      restored.push(item);
    }
  }

  const nextIndex = current
    ? restored.findIndex((item) => item.id === current.id)
    : -1;
  const safeIndex =
    nextIndex >= 0
      ? nextIndex
      : restored.length > 0
        ? Math.min(Math.max(0, state.currentIndex), restored.length - 1)
        : -1;

  return { items: restored, currentIndex: safeIndex };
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
  return state.originalOrder !== undefined
    ? { items: nextItems, currentIndex, originalOrder: state.originalOrder }
    : { items: nextItems, currentIndex };
}

/**
 * Remove uma faixa. Se for a faixa atual, a proxima assume o lugar
 * (ou a anterior, quando era a ultima).
 */
export function removeItem(state: PlaylistQueueState, index: number): PlaylistQueueState {
  if (index < 0 || index >= state.items.length) {
    return state;
  }
  const removed = state.items[index]!;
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
  if (state.originalOrder !== undefined) {
    return {
      items: nextItems,
      currentIndex,
      originalOrder: state.originalOrder.filter((item) => item.id !== removed.id),
    };
  }
  return { items: nextItems, currentIndex };
}
