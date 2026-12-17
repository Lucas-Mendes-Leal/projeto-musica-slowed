import { useCallback, useSyncExternalStore } from 'react';
import type { ParsedLyrics, StoredLyricsRecord } from '../lyrics';
import type { PlayerProgressStore } from '../playerProgressStore';
import { findActiveLineForTrackTime } from '../useTrackLyrics';

export interface LyricsNowLineProps {
  readonly record: StoredLyricsRecord | null;
  readonly parsedLyrics: ParsedLyrics;
  readonly trackDurationSeconds: number;
  readonly progressStore: PlayerProgressStore;
  readonly onOpen: () => void;
}

/**
 * Etapa 16.1: linha da letra que está tocando agora (e a próxima, mais apagada),
 * logo acima da barra Letra / Fila / Mais. Sem título: a frase grande já diz que é a letra. Só re-renderiza quando a linha muda,
 * não a cada atualização de tempo. Sem letra sincronizada, não aparece.
 */
export function LyricsNowLine({
  record,
  parsedLyrics,
  trackDurationSeconds,
  progressStore,
  onOpen,
}: LyricsNowLineProps) {
  const getIndex = useCallback(
    () =>
      findActiveLineForTrackTime(
        record,
        parsedLyrics,
        progressStore.getCurrentTime(),
        trackDurationSeconds,
      ),
    [record, parsedLyrics, progressStore, trackDurationSeconds],
  );
  const activeIndex = useSyncExternalStore(progressStore.subscribe, getIndex, getIndex);

  if (!record || !parsedLyrics.synced || parsedLyrics.lines.length === 0) {
    return null;
  }

  const lines = parsedLyrics.lines;
  const currentText = activeIndex >= 0 ? lines[activeIndex]?.text || '♪' : '♪';
  const nextLine = lines[activeIndex + 1];
  const nextText = nextLine ? nextLine.text || '♪' : null;

  return (
    <button
      type="button"
      onClick={onOpen}
      aria-label={`Abrir letra. Tocando agora: ${currentText}`}
      data-testid="lyrics-now-line"
      className="block min-h-[44px] w-full rounded-l-lg rounded-r-2xl border-l-4 border-violet-400 bg-gradient-to-r from-violet-500/20 via-violet-500/10 to-transparent px-4 py-3 text-left transition hover:from-violet-500/25 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
    >
      {/* Pedido 2: sem o título "Letra"; a frase atual em destaque e a próxima apagada. */}
      {/* O brilho fica no invólucro: no próprio texto ele seria cortado pelo limite de 2 linhas. */}
      <span className="block drop-shadow-[0_0_10px_rgba(167,139,250,0.55)]">
        <span
          key={activeIndex}
          className="line-clamp-2 block animate-lyric-in text-lg font-bold leading-snug text-white motion-reduce:animate-none"
        >
          {currentText}
        </span>
      </span>
      {nextText && (
        <span className="mt-1 block truncate text-sm text-gray-400">{nextText}</span>
      )}
    </button>
  );
}
