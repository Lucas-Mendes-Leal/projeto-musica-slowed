import { useState, type DragEvent } from 'react';
import {
  ChevronDown,
  ChevronUp,
  ListMusic,
  Pause,
  Play,
  Plus,
  Shuffle,
  SkipBack,
  SkipForward,
  X,
} from 'lucide-react';
import type { PlaylistQueueState } from '../playlistQueue';
import {
  CROSSFADE_MAX_SECONDS,
  CROSSFADE_MIN_SECONDS,
  type CrossfadeConfig,
} from '../localPlayer';

export interface PlaylistQueuePanelProps {
  readonly queue: PlaylistQueueState;
  readonly isPlaying: boolean;
  /** Velocidade aplicada na faixa atual, ex.: "0.85x". */
  readonly speedLabel: string;
  readonly busy?: boolean;
  readonly isShuffled?: boolean;
  readonly crossfade?: CrossfadeConfig;
  readonly loopEngaged?: boolean;
  readonly hideTransport?: boolean;
  onTogglePlay(): void;
  onPrevious(): void;
  onNext(): void;
  onSelect(index: number): void;
  onMove(index: number, direction: -1 | 1): void;
  onRemove(index: number): void;
  onAddClick(): void;
  onDropFiles(files: FileList): void;
  onToggleShuffle?(): void;
  onCrossfadeChange?(next: CrossfadeConfig): void;
}

const iconButtonClass =
  'inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-300 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:opacity-30';

const transportButtonClass =
  'inline-flex min-h-[44px] items-center justify-center gap-1.5 rounded-xl border px-2 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 disabled:opacity-40';

export function PlaylistQueuePanel({
  queue,
  isPlaying,
  speedLabel,
  busy = false,
  isShuffled = false,
  crossfade,
  loopEngaged = false,
  hideTransport = false,
  onTogglePlay,
  onPrevious,
  onNext,
  onSelect,
  onMove,
  onRemove,
  onAddClick,
  onDropFiles,
  onToggleShuffle,
  onCrossfadeChange,
}: PlaylistQueuePanelProps) {
  const [dragActive, setDragActive] = useState(false);
  const [organizing, setOrganizing] = useState(false);
  const total = queue.items.length;
  const canPrevious = queue.currentIndex > 0;
  const canNext = queue.currentIndex >= 0 && queue.currentIndex < total - 1;

  function handleDrop(event: DragEvent<HTMLElement>) {
    event.preventDefault();
    setDragActive(false);
    if (event.dataTransfer.files.length > 0) {
      onDropFiles(event.dataTransfer.files);
    }
  }

  return (
    <section
      aria-label="Fila de reprodução"
      onDragOver={(e) => {
        e.preventDefault();
        setDragActive(true);
      }}
      onDragLeave={() => setDragActive(false)}
      onDrop={handleDrop}
      className={`space-y-3 rounded-xl border p-3 transition ${
        dragActive
          ? 'border-violet-400 bg-violet-500/10'
          : 'border-studio-border bg-studio-bg/60'
      }`}
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="inline-flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wider text-gray-400">
          <ListMusic className="h-4 w-4 text-violet-300" aria-hidden="true" />
          <span>
            Fila ({total} {total === 1 ? 'faixa' : 'faixas'})
          </span>
        </h3>
        <div className="flex flex-wrap items-center justify-between gap-2">
          {!hideTransport && total > 1 && onToggleShuffle && (
            <button
              type="button"
              onClick={onToggleShuffle}
              aria-pressed={isShuffled}
              aria-label={isShuffled ? 'Desativar aleatório' : 'Ativar aleatório'}
              className={`inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border px-3 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 ${
                isShuffled
                  ? 'border-violet-400 bg-violet-600/25 text-violet-100'
                  : 'border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 hover:text-white'
              }`}
            >
              <Shuffle className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Aleatório</span>
            </button>
          )}
          {total > 1 && (
            <button
              type="button"
              onClick={() => setOrganizing((prev) => !prev)}
              aria-pressed={organizing}
              className={`inline-flex min-h-[44px] items-center rounded-xl border px-3 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 ${
                organizing
                  ? 'border-violet-500/60 bg-violet-500/15 text-violet-100'
                  : 'border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 hover:text-white'
              }`}
            >
              {organizing ? 'Concluir' : 'Organizar'}
            </button>
          )}
          <button
            type="button"
            onClick={onAddClick}
            disabled={busy}
            className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border border-studio-border bg-studio-card px-3 text-xs font-semibold text-gray-200 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:opacity-50"
          >
            <Plus className="h-4 w-4" aria-hidden="true" />
            <span>Adicionar</span>
          </button>
        </div>
      </div>

      {!hideTransport && (
        <div className="grid grid-cols-3 gap-2">
          <button
            type="button"
            onClick={onPrevious}
            disabled={!canPrevious || busy}
            className={`${transportButtonClass} border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 focus-visible:ring-violet-500`}
          >
            <SkipBack className="h-4 w-4 shrink-0" aria-hidden="true" />
            <span>Anterior</span>
          </button>
          <button
            type="button"
            onClick={onTogglePlay}
            disabled={busy || total === 0}
            aria-label={isPlaying ? 'Pausar fila' : 'Tocar fila'}
            className={`${transportButtonClass} border-violet-500/60 bg-violet-600 text-white hover:bg-violet-500 focus-visible:ring-violet-400`}
          >
            {isPlaying ? (
              <Pause className="h-4 w-4 shrink-0" aria-hidden="true" />
            ) : (
              <Play className="h-4 w-4 shrink-0" aria-hidden="true" />
            )}
            <span>{isPlaying ? 'Pausar' : 'Tocar'}</span>
          </button>
          <button
            type="button"
            onClick={onNext}
            disabled={!canNext || busy}
            className={`${transportButtonClass} border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 focus-visible:ring-violet-500`}
          >
            <span>Próxima</span>
            <SkipForward className="h-4 w-4 shrink-0" aria-hidden="true" />
          </button>
        </div>
      )}

      <ol className="space-y-1.5" aria-label="Faixas na fila">
        {queue.items.map((item, index) => {
          const isCurrent = index === queue.currentIndex;
          const position = index + 1;
          return (
            <li
              key={item.id}
              className={`flex flex-wrap items-center justify-end gap-1.5 rounded-xl border px-1.5 py-1 ${
                isCurrent
                  ? 'border-violet-500/60 bg-violet-500/10'
                  : 'border-transparent'
              }`}
            >
              <button
                type="button"
                onClick={() => onSelect(index)}
                disabled={busy}
                aria-current={isCurrent ? 'true' : undefined}
                title={item.file.name}
                className="flex min-h-[44px] min-w-[60%] flex-1 basis-0 items-center gap-2 rounded-lg px-1.5 text-left text-xs focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:opacity-60"
              >
                <span
                  className={`w-4 shrink-0 text-center ${isCurrent ? 'text-violet-300' : 'text-gray-500'}`}
                  aria-hidden="true"
                >
                  {isCurrent ? '▶' : ''}
                </span>
                <span
                  className={`min-w-0 flex-1 truncate ${
                    isCurrent ? 'font-semibold text-violet-200' : 'text-gray-300'
                  }`}
                >
                  {position}. {item.file.name}
                </span>
                {isCurrent && (
                  <span className="shrink-0 rounded-md border border-violet-500/50 bg-violet-500/15 px-1.5 py-0.5 text-[10px] font-semibold text-violet-100">
                    <span className="sr-only">Faixa atual · </span>
                    {speedLabel}
                  </span>
                )}
              </button>

              {organizing && (
                <div className="flex shrink-0 items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => onMove(index, -1)}
                    disabled={index === 0 || busy}
                    aria-label={`Subir faixa ${position}`}
                    className={iconButtonClass}
                  >
                    <ChevronUp className="h-4 w-4" aria-hidden="true" />
                  </button>
                  <button
                    type="button"
                    onClick={() => onMove(index, 1)}
                    disabled={index === total - 1 || busy}
                    aria-label={`Descer faixa ${position}`}
                    className={iconButtonClass}
                  >
                    <ChevronDown className="h-4 w-4" aria-hidden="true" />
                  </button>
                  <button
                    type="button"
                    onClick={() => onRemove(index)}
                    disabled={isCurrent || busy}
                    aria-label={`Remover faixa ${position} da fila`}
                    title={isCurrent ? 'A faixa atual não pode ser removida' : undefined}
                    className={iconButtonClass}
                  >
                    <X className="h-4 w-4" aria-hidden="true" />
                  </button>
                </div>
              )}
            </li>
          );
        })}
      </ol>

      {total > 1 && crossfade && onCrossfadeChange && (
        <div className="space-y-2 rounded-lg border border-studio-border/80 bg-studio-card/70 px-3 py-2">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="min-w-0">
              <p className="text-xs font-medium text-gray-200">Transição suave</p>
              <p className="text-[11px] text-gray-400">
                {loopEngaged
                  ? 'Desativada enquanto Repetir estiver ligado'
                  : crossfade.enabled
                    ? `Mistura as faixas por ${crossfade.durationSeconds} s com proteção de volume`
                    : 'Passagem direta, sem silêncio entre músicas'}
              </p>
            </div>
            <button
              type="button"
              aria-pressed={crossfade.enabled}
              onClick={() =>
                onCrossfadeChange({ ...crossfade, enabled: !crossfade.enabled })
              }
              className={`min-h-[44px] rounded-xl border px-3 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 ${
                crossfade.enabled
                  ? 'border-violet-400 bg-violet-600/25 text-violet-100'
                  : 'border-studio-border bg-studio-bg text-gray-300 hover:text-white'
              }`}
            >
              {crossfade.enabled ? `Ligada · ${crossfade.durationSeconds} s` : 'Desligada'}
            </button>
          </div>
          {crossfade.enabled && (
            <label className="flex items-center gap-3 text-[11px] text-gray-300">
              <span className="shrink-0">Duração</span>
              <input
                type="range"
                min={CROSSFADE_MIN_SECONDS}
                max={CROSSFADE_MAX_SECONDS}
                step={1}
                value={crossfade.durationSeconds}
                onChange={(e) =>
                  onCrossfadeChange({
                    ...crossfade,
                    durationSeconds: Number(e.target.value),
                  })
                }
                aria-label="Duração da transição suave"
                className="w-full accent-violet-500"
              />
              <span className="w-8 shrink-0 text-right font-semibold text-violet-200">
                {crossfade.durationSeconds} s
              </span>
            </label>
          )}
        </div>
      )}

      {!hideTransport && (
        <p className="text-[11px] text-gray-500">
          Ao terminar, a próxima faixa toca sozinha com o mesmo efeito. A fila
          fica só na memória deste aparelho.
        </p>
      )}
    </section>
  );
}
