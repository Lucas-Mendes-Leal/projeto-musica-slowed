import {
  FileText,
  FolderOpen,
  ListMusic,
  MoreHorizontal,
  Music,
  Pause,
  Play,
  Radio,
  Repeat1,
  Shuffle,
  SkipBack,
  SkipForward,
  SlidersHorizontal,
  Sparkles,
  Upload,
  X,
} from 'lucide-react';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { LoopControls } from '../../popup/components/LoopControls';
import type { LoopPoint, LoopState } from '../../shared/loopRange';
import type { SleepTimerState } from '../sleepTimer';
import { SleepTimerControl } from './SleepTimerControl';

type PlayerSheetTab = 'lyrics' | 'queue' | 'more' | null;

export interface MobilePlayerViewProps {
  readonly hasTrack: boolean;
  readonly trackTitle: string;
  readonly trackAuthor?: string | null;
  readonly thumbnailUrl?: string | null;
  readonly activeEffectLabel: string;
  readonly compareOriginal: boolean;
  readonly decoding: boolean;
  readonly isPlaying: boolean;
  readonly canPrevious: boolean;
  readonly canNext: boolean;
  readonly isShuffled: boolean;
  readonly canShuffle: boolean;
  readonly loop: LoopState;
  readonly duration: number;
  readonly sleepTimer: SleepTimerState;
  readonly queueCount: number;
  readonly waveformNode: ReactNode;
  readonly lyricsNode: ReactNode;
  readonly queueNode: ReactNode;
  readonly onTogglePlay: () => void;
  readonly onPrevious: () => void;
  readonly onNext: () => void;
  readonly onToggleShuffle: () => void;
  readonly onToggleRepeatTrack: () => void;
  readonly onLoopChange: (loop: LoopState) => void;
  readonly onMarkLoopPoint: (point: LoopPoint) => void;
  readonly onStartSleepMinutes: (minutes: number) => void;
  readonly onStartSleepEndOfTrack: () => void;
  readonly onCancelSleepTimer: () => void;
  readonly onOpenEditor: () => void;
  readonly onOpenPlaylists: () => void;
  readonly onPickFile: () => void;
  readonly onOpenRadio?: () => void;
  readonly onLyricsVisibilityChange?: (open: boolean) => void;
}

/**
 * Tela Player limpa para o shell mobile Android (Etapa D2.1 — Opção A refinada):
 * foco em capa, waveform, 5 controles clássicos e barra inferior com Letra | Fila | Mais
 * (com Timer para dormir, Trecho, Rádio e Trocar arquivo dentro de Mais).
 */
export function MobilePlayerView({
  hasTrack,
  trackTitle,
  trackAuthor = null,
  thumbnailUrl = null,
  activeEffectLabel,
  compareOriginal,
  decoding,
  isPlaying,
  canPrevious,
  canNext,
  isShuffled,
  canShuffle,
  loop,
  duration,
  sleepTimer,
  queueCount,
  waveformNode,
  lyricsNode,
  queueNode,
  onTogglePlay,
  onPrevious,
  onNext,
  onToggleShuffle,
  onToggleRepeatTrack,
  onLoopChange,
  onMarkLoopPoint,
  onStartSleepMinutes,
  onStartSleepEndOfTrack,
  onCancelSleepTimer,
  onOpenEditor,
  onOpenPlaylists,
  onPickFile,
  onOpenRadio,
  onLyricsVisibilityChange,
}: MobilePlayerViewProps) {
  const [activeSheet, setActiveSheet] = useState<PlayerSheetTab>(null);
  const [thumbFailed, setThumbFailed] = useState(false);
  const sheetRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    setThumbFailed(false);
  }, [thumbnailUrl]);

  useEffect(() => {
    onLyricsVisibilityChange?.(activeSheet === 'lyrics');
  }, [activeSheet, onLyricsVisibilityChange]);

  useEffect(() => {
    if (!activeSheet) return undefined;
    const timerId = window.setTimeout(() => {
      const el = sheetRef.current;
      if (el && typeof el.scrollIntoView === 'function') {
        el.scrollIntoView({
          behavior: 'smooth',
          block: activeSheet === 'lyrics' ? 'start' : 'nearest',
        });
      }
    }, 40);
    return () => window.clearTimeout(timerId);
  }, [activeSheet]);

  function toggleSheet(tab: Exclude<PlayerSheetTab, null>): void {
    setActiveSheet((current) => (current === tab ? null : tab));
  }

  if (!hasTrack) {
    return (
      <div className="mx-auto flex max-w-md flex-col items-center justify-center px-5 py-12 text-center">
        <div className="mb-4 flex h-20 w-20 items-center justify-center rounded-3xl bg-gradient-to-br from-violet-900/70 via-violet-600/40 to-cyan-500/30 text-violet-200 ring-1 ring-violet-400/30 shadow-xl">
          <Music className="h-9 w-9" aria-hidden="true" />
        </div>
        <h2 className="text-base font-bold text-gray-100">
          Nenhuma música tocando
        </h2>
        <p className="mt-1.5 text-xs leading-relaxed text-gray-400">
          Abra uma playlist ou escolha um áudio do celular.
        </p>

        <div className="mt-6 flex w-full flex-col gap-2.5 sm:flex-row">
          <button
            type="button"
            onClick={onOpenPlaylists}
            className="inline-flex min-h-[48px] flex-1 items-center justify-center gap-2 rounded-2xl bg-violet-600 px-4 text-sm font-semibold text-white shadow-lg transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
          >
            <ListMusic className="h-4 w-4" aria-hidden="true" />
            <span>Abrir Playlists</span>
          </button>
          <button
            type="button"
            disabled={decoding}
            onClick={onPickFile}
            className="inline-flex min-h-[48px] flex-1 items-center justify-center gap-2 rounded-2xl border border-studio-border bg-studio-card px-4 text-sm font-semibold text-gray-100 transition hover:border-violet-500/60 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-50"
          >
            <Upload className="h-4 w-4 text-violet-300" aria-hidden="true" />
            <span>{decoding ? 'Abrindo...' : 'Escolher do celular'}</span>
          </button>
        </div>
      </div>
    );
  }

  const hasMoreIndicator = sleepTimer.active || loop.sectionActive;

  return (
    <div className="bg-gradient-to-b from-violet-500/20 via-studio-bg to-studio-bg">
      <div className="mx-auto max-w-md space-y-5 px-4 pb-8 pt-5">
        {/* Bloco Hero: capa, nome e atalho do efeito */}
        <div className="flex flex-col items-center gap-3 text-center">
          {thumbnailUrl && !thumbFailed ? (
            <img
              src={thumbnailUrl}
              alt={`Capa de ${trackTitle}`}
              onError={() => setThumbFailed(true)}
              className="h-48 w-48 rounded-3xl border border-white/10 bg-studio-card object-cover shadow-2xl sm:h-56 sm:w-56"
            />
          ) : (
            <div className="flex h-48 w-48 items-center justify-center rounded-3xl border border-white/10 bg-gradient-to-br from-violet-900 via-violet-600/80 to-cyan-500/70 text-white shadow-2xl sm:h-56 sm:w-56">
              <Music className="h-16 w-16 opacity-90" aria-hidden="true" />
            </div>
          )}

          <div className="w-full space-y-1">
            <h2
              className="line-clamp-2 text-lg font-bold tracking-tight text-white"
              title={trackTitle}
            >
              {trackTitle}
            </h2>
            {trackAuthor && (
              <p className="truncate text-xs font-medium text-gray-400">
                {trackAuthor}
              </p>
            )}
          </div>

          <button
            type="button"
            onClick={onOpenEditor}
            aria-label="Abrir Estúdio"
            className={`inline-flex min-h-[38px] max-w-full items-center gap-2 rounded-full border px-3.5 py-1.5 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
              compareOriginal
                ? 'border-amber-400/70 bg-amber-500/15 text-amber-100'
                : 'border-violet-400/45 bg-violet-500/15 text-violet-200 hover:bg-violet-500/25'
            }`}
          >
            <Sparkles className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            <span className="truncate">
              {compareOriginal ? 'Som original (A/B)' : activeEffectLabel}
            </span>
            <SlidersHorizontal className="h-3.5 w-3.5 shrink-0 opacity-85" aria-hidden="true" />
          </button>
        </div>

        {/* Waveform limpa */}
        <div>{waveformNode}</div>

        {/* 5 Controles clássicos */}
        <div className="flex items-center justify-around gap-1">
          <button
            type="button"
            disabled={!canShuffle}
            aria-pressed={isShuffled}
            aria-label={isShuffled ? 'Desativar aleatório' : 'Ativar aleatório'}
            onClick={onToggleShuffle}
            className={`inline-flex h-11 w-11 items-center justify-center rounded-full transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-30 ${
              isShuffled
                ? 'bg-violet-500/20 text-violet-300'
                : 'text-gray-400 hover:bg-white/5 hover:text-white'
            }`}
          >
            <Shuffle className="h-4 w-4" aria-hidden="true" />
          </button>

          <button
            type="button"
            disabled={!canPrevious || decoding}
            aria-label="Anterior"
            onClick={onPrevious}
            className="inline-flex h-12 w-12 items-center justify-center rounded-full text-gray-100 transition hover:bg-white/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-30"
          >
            <SkipBack className="h-5 w-5" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={onTogglePlay}
            aria-label={isPlaying ? 'Pausar' : 'Tocar'}
            className="inline-flex h-14 w-14 items-center justify-center rounded-full bg-violet-600 text-white shadow-xl transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
          >
            {isPlaying ? (
              <Pause className="h-6 w-6" aria-hidden="true" />
            ) : (
              <Play className="ml-0.5 h-6 w-6" aria-hidden="true" />
            )}
          </button>

          <button
            type="button"
            disabled={!canNext || decoding}
            aria-label="Próxima"
            onClick={onNext}
            className="inline-flex h-12 w-12 items-center justify-center rounded-full text-gray-100 transition hover:bg-white/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-30"
          >
            <SkipForward className="h-5 w-5" aria-hidden="true" />
          </button>

          <button
            type="button"
            aria-pressed={loop.repeatTrack}
            aria-label="Repetir música"
            onClick={onToggleRepeatTrack}
            className={`inline-flex h-11 w-11 items-center justify-center rounded-full transition focus:outline-none focus-visible:ring-2 focus-visible:ring-amber-400 ${
              loop.repeatTrack
                ? 'bg-amber-500/20 text-amber-300'
                : 'text-gray-400 hover:bg-white/5 hover:text-white'
            }`}
          >
            <Repeat1 className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>

        {/* Barra de 3 ações: Letra · Fila · Mais */}
        <div className="grid grid-cols-3 gap-2 border-t border-studio-border/80 pt-3">
          <button
            type="button"
            aria-pressed={activeSheet === 'lyrics'}
            onClick={() => toggleSheet('lyrics')}
            className={`inline-flex min-h-[44px] items-center justify-center gap-1.5 rounded-xl border px-2 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
              activeSheet === 'lyrics'
                ? 'border-violet-400 bg-violet-500/20 text-violet-100'
                : 'border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/50'
            }`}
          >
            <FileText className="h-4 w-4 text-violet-300" aria-hidden="true" />
            <span>Letra</span>
          </button>

          <button
            type="button"
            aria-pressed={activeSheet === 'queue'}
            onClick={() => toggleSheet('queue')}
            className={`inline-flex min-h-[44px] items-center justify-center gap-1.5 rounded-xl border px-2 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
              activeSheet === 'queue'
                ? 'border-violet-400 bg-violet-500/20 text-violet-100'
                : 'border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/50'
            }`}
          >
            <ListMusic className="h-4 w-4 text-violet-300" aria-hidden="true" />
            <span>{queueCount > 0 ? `Fila (${queueCount})` : 'Fila'}</span>
          </button>

          <button
            type="button"
            aria-pressed={activeSheet === 'more'}
            onClick={() => toggleSheet('more')}
            className={`relative inline-flex min-h-[44px] items-center justify-center gap-1.5 rounded-xl border px-2 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
              activeSheet === 'more'
                ? 'border-violet-400 bg-violet-500/20 text-violet-100'
                : 'border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/50'
            }`}
          >
            <MoreHorizontal className="h-4 w-4 text-gray-300" aria-hidden="true" />
            <span>Mais</span>
            {hasMoreIndicator && (
              <span
                className={`h-2 w-2 rounded-full ${
                  loop.sectionActive ? 'bg-amber-400' : 'bg-cyan-400'
                }`}
                aria-hidden="true"
              />
            )}
          </button>
        </div>

        {/* Painéis contextuais sob demanda */}
        {activeSheet === 'lyrics' && (
          <section
            ref={sheetRef}
            aria-label="Painel de letra"
            className="scroll-mt-16 space-y-2 rounded-2xl border border-studio-border bg-studio-card p-3"
          >
            <div className="flex items-center justify-between">
              <h3 className="text-xs font-semibold uppercase tracking-wider text-gray-400">
                Letra
              </h3>
              <button
                type="button"
                aria-label="Fechar Letra"
                onClick={() => setActiveSheet(null)}
                className="inline-flex h-8 w-8 items-center justify-center rounded-lg text-gray-400 hover:bg-white/10 hover:text-white"
              >
                <X className="h-4 w-4" aria-hidden="true" />
              </button>
            </div>
            {lyricsNode}
          </section>
        )}

        {activeSheet === 'queue' && (
          <section
            ref={sheetRef}
            aria-label="Painel da fila"
            className="scroll-mt-16 space-y-2 rounded-2xl border border-studio-border bg-studio-card p-3"
          >
            <div className="flex items-center justify-between">
              <h3 className="text-xs font-semibold uppercase tracking-wider text-gray-400">
                Fila de reprodução
              </h3>
              <button
                type="button"
                aria-label="Fechar Fila"
                onClick={() => setActiveSheet(null)}
                className="inline-flex h-8 w-8 items-center justify-center rounded-lg text-gray-400 hover:bg-white/10 hover:text-white"
              >
                <X className="h-4 w-4" aria-hidden="true" />
              </button>
            </div>
            {queueNode ?? (
              <p className="py-3 text-center text-xs text-gray-400">
                Só esta música carregada no momento.
              </p>
            )}
          </section>
        )}

        {activeSheet === 'more' && (
          <section
            ref={sheetRef}
            aria-label="Mais opções do player"
            className="scroll-mt-16 space-y-3 rounded-2xl border border-studio-border bg-studio-card p-4"
          >
            <div className="flex items-center justify-between">
              <h3 className="text-xs font-semibold uppercase tracking-wider text-gray-400">
                Mais opções
              </h3>
              <button
                type="button"
                aria-label="Fechar Mais opções"
                onClick={() => setActiveSheet(null)}
                className="inline-flex h-8 w-8 items-center justify-center rounded-lg text-gray-400 hover:bg-white/10 hover:text-white"
              >
                <X className="h-4 w-4" aria-hidden="true" />
              </button>
            </div>

            <SleepTimerControl
              state={sleepTimer}
              onStartMinutes={onStartSleepMinutes}
              onStartEndOfTrack={onStartSleepEndOfTrack}
              onCancel={onCancelSleepTimer}
            />

            <LoopControls
              sectionOnly
              loop={loop}
              duration={duration > 0 ? duration : null}
              onChange={onLoopChange}
              onMarkPoint={onMarkLoopPoint}
            />

            <div className="flex flex-wrap gap-2 pt-1">
              {onOpenRadio && (
                <button
                  type="button"
                  onClick={onOpenRadio}
                  className="inline-flex min-h-[44px] flex-1 items-center justify-center gap-1.5 rounded-xl border border-studio-border bg-studio-bg px-3 text-xs font-semibold text-gray-200 transition hover:border-cyan-400/60 hover:text-cyan-200"
                >
                  <Radio className="h-3.5 w-3.5 text-cyan-300" aria-hidden="true" />
                  <span>Rádio desta música</span>
                </button>
              )}

              <button
                type="button"
                disabled={decoding}
                onClick={onPickFile}
                className="inline-flex min-h-[44px] flex-1 items-center justify-center gap-1.5 rounded-xl border border-studio-border bg-studio-bg px-3 text-xs font-semibold text-gray-200 transition hover:border-violet-500/60 hover:text-white disabled:opacity-50"
              >
                <FolderOpen className="h-3.5 w-3.5 text-violet-300" aria-hidden="true" />
                <span>Trocar arquivo</span>
              </button>
            </div>
          </section>
        )}
      </div>
    </div>
  );
}
