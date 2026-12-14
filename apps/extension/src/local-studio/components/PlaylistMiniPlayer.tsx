import {
  MoreHorizontal,
  Music,
  Pause,
  Play,
  Radio,
  Shuffle,
  SkipForward,
} from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { type PlayerProgressStore } from '../playerProgressStore';

export interface MiniPlayerTrackInfo {
  readonly title: string;
  readonly author?: string | null;
  readonly thumbnailUrl?: string | null;
}

interface PlaylistMiniPlayerProps {
  readonly track: MiniPlayerTrackInfo | null;
  readonly isPlaying: boolean;
  readonly hasNext: boolean;
  readonly effectLabel: string;
  readonly isShuffled?: boolean;
  readonly canShuffle?: boolean;
  readonly progressStore?: PlayerProgressStore | null;
  readonly durationSeconds?: number;
  readonly onTogglePlay: () => void;
  readonly onNext: () => void;
  readonly onOpenStudio: () => void;
  readonly onToggleShuffle?: () => void;
  readonly onOpenRadio?: () => void;
}

/**
 * Barra fina isolada no rodapé do Mini-Player: assina `progressStore` direto no DOM para
 * atualizar o progresso suavemente com zero re-renders em toda a árvore React (Etapa D1.2 / P3.2).
 */
function LiveMiniProgressBar({
  progressStore,
  durationSeconds,
}: {
  readonly progressStore: PlayerProgressStore;
  readonly durationSeconds: number;
}) {
  const barRef = useRef<HTMLDivElement | null>(null);
  const fillRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    const apply = () => {
      const currentTime = progressStore.getCurrentTime();
      const ratio =
        Number.isFinite(durationSeconds) && durationSeconds > 0
          ? Math.min(1, Math.max(0, currentTime / durationSeconds))
          : 0;
      const pct = Math.round(ratio * 100);
      barRef.current?.setAttribute('aria-valuenow', String(pct));
      if (fillRef.current) {
        fillRef.current.style.width = `${(ratio * 100).toFixed(2)}%`;
      }
    };

    apply();
    return progressStore.subscribe(apply);
  }, [progressStore, durationSeconds]);

  return (
    <div
      ref={barRef}
      role="progressbar"
      aria-label="Progresso da música"
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={0}
      className="h-[3px] w-full bg-white/10"
    >
      <div
        ref={fillRef}
        className="h-full bg-gradient-to-r from-violet-400 to-cyan-400 transition-[width] duration-300"
        style={{ width: '0.00%' }}
      />
    </div>
  );
}

/** Tocador compacto fixo no rodapé das abas Playlists e Estúdio (Etapas 12.3 e D1.2). */
export function PlaylistMiniPlayer({
  track,
  isPlaying,
  hasNext,
  effectLabel,
  isShuffled = false,
  canShuffle = false,
  progressStore = null,
  durationSeconds = 0,
  onTogglePlay,
  onNext,
  onOpenStudio,
  onToggleShuffle,
  onOpenRadio,
}: PlaylistMiniPlayerProps) {
  const [thumbFailed, setThumbFailed] = useState(false);
  const [actionsOpen, setActionsOpen] = useState(false);
  const thumbUrl = track?.thumbnailUrl ?? '';

  useEffect(() => {
    setThumbFailed(false);
  }, [thumbUrl]);

  useEffect(() => {
    if (!track) {
      setActionsOpen(false);
    }
  }, [track]);

  if (!track) {
    return null;
  }

  const showShuffleAction = Boolean(canShuffle && onToggleShuffle);
  const showRadioAction = Boolean(onOpenRadio);
  const hasExtraActions = showShuffleAction || showRadioAction;

  return (
    <div className="pointer-events-none fixed inset-x-0 bottom-0 z-30 px-2.5 pb-2 pt-1">
      <aside
        aria-label="Tocador em execução"
        className="pointer-events-auto mx-auto max-w-5xl overflow-hidden rounded-2xl border border-violet-500/40 bg-gradient-to-r from-[#1E1733]/95 via-studio-card/95 to-studio-card/95 shadow-2xl backdrop-blur-md"
      >
        {actionsOpen && hasExtraActions && (
          <div className="flex flex-wrap items-center gap-2 border-b border-studio-border/70 bg-studio-bg/60 px-3 py-2">
            {showShuffleAction && onToggleShuffle && (
              <button
                type="button"
                onClick={onToggleShuffle}
                aria-pressed={isShuffled}
                aria-label={isShuffled ? 'Desativar aleatório' : 'Ativar aleatório'}
                className={`inline-flex min-h-[40px] items-center gap-1.5 rounded-xl border px-3 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                  isShuffled
                    ? 'border-violet-400 bg-violet-600/25 text-violet-100'
                    : 'border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 hover:text-white'
                }`}
              >
                <Shuffle className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Aleatório</span>
              </button>
            )}

            {showRadioAction && onOpenRadio && (
              <button
                type="button"
                onClick={onOpenRadio}
                aria-label="Rádio desta música"
                className="inline-flex min-h-[40px] items-center gap-1.5 rounded-xl border border-studio-border bg-studio-card px-3 text-xs font-semibold text-gray-200 transition hover:border-cyan-400/60 hover:text-cyan-200 focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400"
              >
                <Radio className="h-3.5 w-3.5 text-cyan-300" aria-hidden="true" />
                <span>Rádio desta música</span>
              </button>
            )}
          </div>
        )}

        <div className="flex items-center gap-2.5 px-3 py-2">
          <button
            type="button"
            onClick={onOpenStudio}
            aria-label={`Abrir efeitos para ${track.title}`}
            className="flex min-h-[44px] min-w-0 flex-1 items-center gap-2.5 rounded-xl px-0.5 text-left transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
          >
            {thumbUrl && !thumbFailed ? (
              <img
                src={thumbUrl}
                alt={`Capa de ${track.title}`}
                onError={() => setThumbFailed(true)}
                className="h-10 w-10 shrink-0 rounded-xl border border-studio-border bg-studio-bg object-cover"
              />
            ) : (
              <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-violet-300">
                <Music className="h-5 w-5" aria-hidden="true" />
              </div>
            )}

            <div className="min-w-0 flex-1">
              <p className="truncate text-[13px] font-semibold text-gray-100">
                {track.title}
              </p>
              <p className="truncate text-[11px] font-medium text-violet-300">
                {effectLabel}
                {isShuffled ? ' · Aleatório' : ''}
              </p>
            </div>
          </button>

          <div className="flex shrink-0 items-center gap-1">
            {hasExtraActions && (
              <button
                type="button"
                onClick={() => setActionsOpen((open) => !open)}
                aria-expanded={actionsOpen}
                aria-label="Mais ações do tocador"
                title="Mais ações do tocador"
                className={`relative inline-flex h-10 w-10 items-center justify-center rounded-full transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                  actionsOpen
                    ? 'bg-white/15 text-white'
                    : 'text-gray-300 hover:bg-white/10 hover:text-white'
                }`}
              >
                <MoreHorizontal className="h-4 w-4" aria-hidden="true" />
                {isShuffled && !actionsOpen && (
                  <span
                    className="absolute right-2 top-2 h-1.5 w-1.5 rounded-full bg-violet-400"
                    aria-hidden="true"
                  />
                )}
              </button>
            )}

            <button
              type="button"
              onClick={onTogglePlay}
              aria-label={isPlaying ? 'Pausar' : 'Tocar'}
              className="inline-flex h-10 w-10 items-center justify-center rounded-full bg-violet-600 text-white shadow-md transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
            >
              {isPlaying ? (
                <Pause className="h-4 w-4" aria-hidden="true" />
              ) : (
                <Play className="h-4 w-4" aria-hidden="true" />
              )}
            </button>

            <button
              type="button"
              disabled={!hasNext}
              onClick={onNext}
              aria-label="Próxima"
              className="inline-flex h-10 w-10 items-center justify-center rounded-full text-gray-200 transition hover:bg-white/10 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-35"
            >
              <SkipForward className="h-4 w-4" aria-hidden="true" />
            </button>
          </div>
        </div>

        {progressStore && (
          <LiveMiniProgressBar
            progressStore={progressStore}
            durationSeconds={durationSeconds}
          />
        )}
      </aside>
    </div>
  );
}
