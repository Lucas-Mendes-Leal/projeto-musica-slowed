import { FileText } from 'lucide-react';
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
 * logo acima da barra Letra / Fila / Mais. Só re-renderiza quando a linha muda,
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
      className="block min-h-[44px] w-full rounded-2xl border border-violet-400/25 bg-violet-500/10 px-4 py-2.5 text-left transition hover:border-violet-400/50 hover:bg-violet-500/15 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
    >
      <span className="mb-1 flex items-center gap-1.5 text-[10px] font-semibold uppercase tracking-wider text-violet-300">
        <FileText className="h-3 w-3" aria-hidden="true" />
        Letra
      </span>
      <span className="line-clamp-2 block text-sm font-semibold leading-snug text-white">
        {currentText}
      </span>
      {nextText && (
        <span className="mt-0.5 block truncate text-xs text-gray-400">{nextText}</span>
      )}
    </button>
  );
}
