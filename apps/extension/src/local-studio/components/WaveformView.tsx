import { useRef, useState, type KeyboardEvent, type MouseEvent, type PointerEvent } from 'react';
import { formatMinutesSeconds } from '../../shared/textFormat';

interface WaveformViewProps {
  readonly peaks: readonly number[];
  readonly currentTime: number;
  readonly duration: number;
  readonly estimatedOutputDuration: number;
  readonly onSeek: (seconds: number) => void;
  /** Fase 10: trecho marcado para repetir (destacado em âmbar quando ligado). */
  readonly loopRegion?: { readonly start: number; readonly end: number; readonly active: boolean } | null;
}

export function formatTime(seconds: number): string {
  return formatMinutesSeconds(seconds);
}

/** Margem interna da barra (`px-3`): as barrinhas começam e terminam aqui. */
const WAVEFORM_INNER_PADDING_PX = 12;
/** Encostar a até 8 px do começo das barrinhas (ou na margem) volta para 0:00. */
const SNAP_TO_START_PX = 8;

/**
 * Posição (0–1) do dedo sobre as barrinhas. Mede só a área das barrinhas, sem a
 * margem, e tocar perto do começo volta exatamente para o início da música.
 */
export function waveformRatioFromX(clientX: number, rectLeft: number, rectWidth: number): number {
  const innerLeft = rectLeft + WAVEFORM_INNER_PADDING_PX;
  const innerWidth = rectWidth - WAVEFORM_INNER_PADDING_PX * 2;
  if (innerWidth <= 0) {
    return rectWidth > 0 ? Math.min(1, Math.max(0, (clientX - rectLeft) / rectWidth)) : 0;
  }
  if (clientX - innerLeft <= SNAP_TO_START_PX) return 0;
  return Math.min(1, Math.max(0, (clientX - innerLeft) / innerWidth));
}

export function WaveformView({
  peaks,
  currentTime,
  duration,
  estimatedOutputDuration,
  onSeek,
  loopRegion = null,
}: WaveformViewProps) {
  // Enquanto o dedo arrasta, a barra e o tempo acompanham o dedo; a música só pula ao soltar.
  const [dragTime, setDragTime] = useState<number | null>(null);
  const draggingPointerRef = useRef<number | null>(null);
  const ignoreNextClickRef = useRef(false);
  const shownTime = dragTime ?? currentTime;
  const progress = duration > 0 ? Math.min(1, Math.max(0, shownTime / duration)) : 0;
  const bars = peaks.length > 0 ? peaks : new Array<number>(60).fill(0.15);
  const region =
    loopRegion && duration > 0
      ? {
          left: Math.min(100, Math.max(0, (loopRegion.start / duration) * 100)),
          right: Math.min(100, Math.max(0, (loopRegion.end / duration) * 100)),
          active: loopRegion.active,
        }
      : null;

  function timeFromPointer(clientX: number, target: HTMLDivElement): number | null {
    if (duration <= 0) return null;
    const rect = target.getBoundingClientRect();
    if (rect.width <= 0) return null;
    return waveformRatioFromX(clientX, rect.left, rect.width) * duration;
  }

  function handlePointerDown(event: PointerEvent<HTMLDivElement>) {
    if (event.button > 0) return;
    const time = timeFromPointer(event.clientX, event.currentTarget);
    if (time === null) return;
    draggingPointerRef.current = event.pointerId;
    event.currentTarget.setPointerCapture?.(event.pointerId);
    setDragTime(time);
  }

  function handlePointerMove(event: PointerEvent<HTMLDivElement>) {
    if (draggingPointerRef.current !== event.pointerId) return;
    const time = timeFromPointer(event.clientX, event.currentTarget);
    if (time !== null) setDragTime(time);
  }

  function handlePointerUp(event: PointerEvent<HTMLDivElement>) {
    if (draggingPointerRef.current !== event.pointerId) return;
    draggingPointerRef.current = null;
    const time = timeFromPointer(event.clientX, event.currentTarget) ?? dragTime;
    setDragTime(null);
    if (time !== null) {
      ignoreNextClickRef.current = true;
      onSeek(time);
    }
  }

  /** O navegador tomou o gesto (ex.: rolar a tela para cima): desiste sem mudar a música. */
  function handlePointerCancel(event: PointerEvent<HTMLDivElement>) {
    if (draggingPointerRef.current !== event.pointerId) return;
    draggingPointerRef.current = null;
    setDragTime(null);
  }

  function handleClick(event: MouseEvent<HTMLDivElement>) {
    // O toque já foi tratado no soltar do dedo; o clique que vem logo depois é ignorado.
    if (ignoreNextClickRef.current) {
      ignoreNextClickRef.current = false;
      return;
    }
    const time = timeFromPointer(event.clientX, event.currentTarget);
    if (time !== null) onSeek(time);
  }

  function handleKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (duration <= 0) return;
    if (event.key === 'ArrowRight') {
      event.preventDefault();
      onSeek(Math.min(duration, currentTime + 5));
    } else if (event.key === 'ArrowLeft') {
      event.preventDefault();
      onSeek(Math.max(0, currentTime - 5));
    } else if (event.key === 'Home') {
      event.preventDefault();
      onSeek(0);
    } else if (event.key === 'End') {
      event.preventDefault();
      onSeek(duration);
    }
  }

  return (
    <div className="space-y-2">
      <div
        role="slider"
        tabIndex={0}
        aria-label="Posição da música"
        aria-valuemin={0}
        aria-valuemax={Math.round(duration)}
        aria-valuenow={Math.round(shownTime)}
        aria-valuetext={`${formatTime(shownTime)} de ${formatTime(duration)}`}
        data-dragging={dragTime !== null ? 'true' : 'false'}
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={handlePointerUp}
        onPointerCancel={handlePointerCancel}
        onClick={handleClick}
        onKeyDown={handleKeyDown}
        className="relative flex h-20 w-full cursor-pointer touch-pan-y select-none items-end gap-[2px] rounded-xl border border-studio-border bg-studio-bg px-3 py-2.5 focus:outline-none focus:ring-2 focus:ring-violet-500"
      >
        {region && region.right > region.left && (
          <div aria-hidden="true" className="pointer-events-none absolute inset-y-1 left-3 right-3">
            <div
              data-testid="trecho-repetir"
              data-active={region.active ? 'true' : 'false'}
              style={{ left: `${region.left}%`, width: `${region.right - region.left}%` }}
              className={`absolute inset-y-0 rounded-md border-x-2 ${
                region.active
                  ? 'border-amber-400 bg-amber-400/15'
                  : 'border-dashed border-gray-500 bg-gray-500/10'
              }`}
            />
          </div>
        )}
        {bars.map((peak, index) => {
          const barProgress = (index + 0.5) / bars.length;
          const isPlayed = barProgress <= progress;
          const heightPercent = Math.max(12, Math.round(peak * 100));

          return (
            <span
              key={index}
              aria-hidden="true"
              style={{ height: `${heightPercent}%` }}
              className={`min-w-0 flex-1 rounded-full transition-colors ${
                isPlayed ? 'bg-violet-400' : 'bg-gray-700 hover:bg-gray-600'
              }`}
            />
          );
        })}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-gray-400">
        <span className="font-mono text-gray-200">
          {formatTime(shownTime)} / {formatTime(duration)}
        </span>
        {loopRegion && (
          <span className={loopRegion.active ? 'text-amber-200' : 'text-gray-400'}>
            Trecho: <span className="font-mono">{formatTime(loopRegion.start)}</span> –{' '}
            <span className="font-mono">{formatTime(loopRegion.end)}</span>
            {loopRegion.active ? ' (repetindo)' : ' (desligado)'}
          </span>
        )}
        <span>
          Com o efeito:{' '}
          <strong className="font-mono text-violet-200">
            {formatTime(estimatedOutputDuration)}
          </strong>
        </span>
      </div>
    </div>
  );
}
