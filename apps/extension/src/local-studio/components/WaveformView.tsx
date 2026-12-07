import type { KeyboardEvent, MouseEvent } from 'react';

interface WaveformViewProps {
  readonly peaks: readonly number[];
  readonly currentTime: number;
  readonly duration: number;
  readonly estimatedOutputDuration: number;
  readonly onSeek: (seconds: number) => void;
}

export function formatTime(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds < 0) {
    return '00:00';
  }
  const rounded = Math.floor(seconds);
  const mins = Math.floor(rounded / 60);
  const secs = rounded % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

export function WaveformView({
  peaks,
  currentTime,
  duration,
  estimatedOutputDuration,
  onSeek,
}: WaveformViewProps) {
  const progress = duration > 0 ? Math.min(1, Math.max(0, currentTime / duration)) : 0;
  const bars = peaks.length > 0 ? peaks : new Array<number>(60).fill(0.15);

  function handleClick(event: MouseEvent<HTMLDivElement>) {
    if (duration <= 0) return;
    const rect = event.currentTarget.getBoundingClientRect();
    if (rect.width <= 0) return;
    const ratio = Math.min(1, Math.max(0, (event.clientX - rect.left) / rect.width));
    onSeek(ratio * duration);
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
        aria-valuenow={Math.round(currentTime)}
        aria-valuetext={`${formatTime(currentTime)} de ${formatTime(duration)}`}
        onClick={handleClick}
        onKeyDown={handleKeyDown}
        className="flex h-20 w-full cursor-pointer items-end gap-[2px] rounded-xl border border-studio-border bg-studio-bg px-3 py-2.5 focus:outline-none focus:ring-2 focus:ring-violet-500"
      >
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
          {formatTime(currentTime)} / {formatTime(duration)}
        </span>
        <span>
          Duração final estimada:{' '}
          <strong className="font-mono text-violet-200">
            {formatTime(estimatedOutputDuration)}
          </strong>
        </span>
      </div>
    </div>
  );
}
