import { Music, Pause, Play, Radio, Shuffle, SkipForward } from 'lucide-react';
import { useEffect, useState } from 'react';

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
  readonly onTogglePlay: () => void;
  readonly onNext: () => void;
  readonly onOpenStudio: () => void;
  readonly onToggleShuffle?: () => void;
  readonly onOpenRadio?: () => void;
}

/** Tocador compacto fixo no rodapé da tela Playlists (Etapa 12.3). */
export function PlaylistMiniPlayer({
  track,
  isPlaying,
  hasNext,
  effectLabel,
  isShuffled = false,
  canShuffle = false,
  onTogglePlay,
  onNext,
  onOpenStudio,
  onToggleShuffle,
  onOpenRadio,
}: PlaylistMiniPlayerProps) {
  const [thumbFailed, setThumbFailed] = useState(false);
  const thumbUrl = track?.thumbnailUrl ?? '';

  useEffect(() => {
    setThumbFailed(false);
  }, [thumbUrl]);

  if (!track) {
    return null;
  }

  return (
    <aside
      aria-label="Tocador em execução"
      className="sticky bottom-2 z-20 rounded-2xl border border-violet-500/40 bg-studio-card/95 px-3 py-2.5 shadow-xl backdrop-blur"
    >
      <div className="flex items-center gap-2.5">
        <button
          type="button"
          onClick={onOpenStudio}
          aria-label={`Abrir efeitos para ${track.title}`}
          className="flex min-h-[44px] min-w-0 flex-1 items-center gap-2.5 rounded-xl px-1 text-left transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
        >
          {thumbUrl && !thumbFailed ? (
            <img
              src={thumbUrl}
              alt={`Capa de ${track.title}`}
              onError={() => setThumbFailed(true)}
              className="h-11 w-11 shrink-0 rounded-lg border border-studio-border bg-studio-bg object-cover"
            />
          ) : (
            <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-lg border border-studio-border bg-studio-bg text-violet-300">
              <Music className="h-5 w-5" aria-hidden="true" />
            </div>
          )}

          <div className="min-w-0 flex-1">
            <p className="truncate text-xs font-semibold text-gray-100">
              {track.title}
            </p>
            <p className="truncate text-[11px] font-medium text-violet-300">
              {effectLabel}
            </p>
          </div>
        </button>

        <div className="flex shrink-0 items-center gap-1.5">
          {onOpenRadio && (
            <button
              type="button"
              onClick={onOpenRadio}
              aria-label="Rádio desta música"
              title="Rádio desta música"
              className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-200 transition hover:border-cyan-400/60 hover:text-cyan-200 focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400"
            >
              <Radio className="h-4 w-4" aria-hidden="true" />
            </button>
          )}

          {canShuffle && onToggleShuffle && (
            <button
              type="button"
              onClick={onToggleShuffle}
              aria-pressed={isShuffled}
              aria-label={isShuffled ? 'Desativar aleatório' : 'Ativar aleatório'}
              className={`inline-flex h-11 w-11 items-center justify-center rounded-xl border transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                isShuffled
                  ? 'border-violet-400 bg-violet-600/25 text-violet-200'
                  : 'border-studio-border bg-studio-bg text-gray-300 hover:border-violet-500/60 hover:text-white'
              }`}
            >
              <Shuffle className="h-4 w-4" aria-hidden="true" />
            </button>
          )}

          <button
            type="button"
            onClick={onTogglePlay}
            aria-label={isPlaying ? 'Pausar' : 'Tocar'}
            className="inline-flex h-11 w-11 items-center justify-center rounded-xl bg-violet-600 text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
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
            className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-200 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-35"
          >
            <SkipForward className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
      </div>
    </aside>
  );
}
