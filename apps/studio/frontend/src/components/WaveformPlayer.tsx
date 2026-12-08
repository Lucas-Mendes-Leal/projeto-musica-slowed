import { Pause, Play, RefreshCw, ZoomIn, ZoomOut } from 'lucide-react';
import { useEffect, useMemo, useRef, useState } from 'react';
import type { PresetFamily } from '@slowcore/audio-presets';
import type { TrackWaveform } from '../types/studio.js';
import { formatSeconds, getFamilyAccent } from '../utils/formatters.js';

interface WaveformPlayerProps {
  waveform: TrackWaveform | null;
  waveformLoading: boolean;
  originalAudioUrl: string | null;
  processedAudioUrl: string | null;
  trackTitle: string | null;
  family: PresetFamily;
  fallbackDurationSeconds: number | null;
}

export function WaveformPlayer({
  waveform,
  waveformLoading,
  originalAudioUrl,
  processedAudioUrl,
  trackTitle,
  family,
  fallbackDurationSeconds,
}: WaveformPlayerProps) {
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const trackContainerRef = useRef<HTMLDivElement | null>(null);

  const [sourceMode, setSourceMode] = useState<'original' | 'processed'>('original');
  const [isPlaying, setIsPlaying] = useState(false);
  const [currentTime, setCurrentTime] = useState(0);
  const [audioDuration, setAudioDuration] = useState(0);
  const [zoomed, setZoomed] = useState(false);

  const accent = getFamilyAccent(family);

  useEffect(() => {
    setSourceMode(processedAudioUrl ? 'processed' : 'original');
  }, [processedAudioUrl]);

  useEffect(() => {
    setCurrentTime(0);
    setIsPlaying(false);
  }, [originalAudioUrl]);

  const activeUrl =
    sourceMode === 'processed' && processedAudioUrl ? processedAudioUrl : originalAudioUrl;

  const duration =
    audioDuration > 0
      ? audioDuration
      : waveform?.durationSeconds ?? fallbackDurationSeconds ?? 0;

  const progressRatio = duration > 0 ? Math.min(1, Math.max(0, currentTime / duration)) : 0;

  const bars = useMemo(() => {
    const raw = waveform?.bars?.length ? waveform.bars : Array.from({ length: 72 }, () => 0.2);
    if (!zoomed || raw.length <= 48) {
      return raw;
    }
    const windowSize = Math.max(36, Math.floor(raw.length / 2));
    const center = Math.floor(progressRatio * raw.length);
    const start = Math.max(0, Math.min(raw.length - windowSize, center - Math.floor(windowSize / 2)));
    return raw.slice(start, start + windowSize);
  }, [waveform, zoomed, progressRatio]);

  function togglePlayback() {
    const el = audioRef.current;
    if (!el || !activeUrl) return;
    if (isPlaying) {
      el.pause();
      setIsPlaying(false);
    } else {
      void el.play().then(() => setIsPlaying(true)).catch(() => setIsPlaying(false));
    }
  }

  function seekToRatio(ratio: number) {
    if (duration <= 0) return;
    const clamped = Math.min(1, Math.max(0, ratio));
    const targetTime = clamped * duration;
    setCurrentTime(targetTime);
    if (audioRef.current) {
      audioRef.current.currentTime = targetTime;
    }
  }

  function handlePointerSeek(event: React.MouseEvent<HTMLDivElement>) {
    if (!trackContainerRef.current || duration <= 0) return;
    const rect = trackContainerRef.current.getBoundingClientRect();
    if (rect.width <= 0) return;
    const ratio = (event.clientX - rect.left) / rect.width;
    seekToRatio(ratio);
  }

  function handleKeySeek(event: React.KeyboardEvent<HTMLDivElement>) {
    if (duration <= 0) return;
    const step = 5;
    if (event.key === 'ArrowRight') {
      event.preventDefault();
      seekToRatio((currentTime + step) / duration);
    } else if (event.key === 'ArrowLeft') {
      event.preventDefault();
      seekToRatio((currentTime - step) / duration);
    } else if (event.key === 'Home') {
      event.preventDefault();
      seekToRatio(0);
    } else if (event.key === 'End') {
      event.preventDefault();
      seekToRatio(1);
    } else if (event.key === ' ') {
      event.preventDefault();
      togglePlayback();
    }
  }

  return (
    <section
      aria-label="Player e forma de onda"
      className="rounded-xl border border-studio-border bg-studio-bg/90 p-4"
    >
      {activeUrl && (
        <audio
          ref={audioRef}
          src={activeUrl}
          preload="metadata"
          onLoadedMetadata={(e) => setAudioDuration(e.currentTarget.duration || 0)}
          onTimeUpdate={(e) => setCurrentTime(e.currentTarget.currentTime)}
          onEnded={() => setIsPlaying(false)}
          onPause={() => setIsPlaying(false)}
          onPlay={() => setIsPlaying(true)}
        />
      )}

      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <div className="min-w-0">
          <p className="truncate text-xs font-medium uppercase tracking-wider text-slate-400">
            Forma de onda · {trackTitle || 'Nenhuma faixa selecionada'}
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <div
            role="group"
            aria-label="Comparar áudio original e versão processada"
            className="inline-flex rounded-lg border border-studio-border bg-studio-card p-0.5 text-xs"
          >
            <button
              type="button"
              onClick={() => setSourceMode('original')}
              className={`rounded-md px-2.5 py-1 font-medium transition ${
                sourceMode === 'original'
                  ? 'bg-slate-700 text-white'
                  : 'text-slate-400 hover:text-white'
              }`}
            >
              Original
            </button>
            <button
              type="button"
              disabled={!processedAudioUrl}
              onClick={() => setSourceMode('processed')}
              className={`rounded-md px-2.5 py-1 font-medium transition ${
                sourceMode === 'processed' && processedAudioUrl
                  ? 'bg-violet-600 text-white'
                  : 'text-slate-400 hover:text-white disabled:cursor-not-allowed disabled:opacity-40'
              }`}
            >
              Versão pronta
            </button>
          </div>

          <button
            type="button"
            onClick={() => setZoomed((prev) => !prev)}
            aria-pressed={zoomed}
            className="inline-flex items-center gap-1 rounded-lg border border-studio-border bg-studio-card px-2.5 py-1 text-xs font-medium text-slate-200 hover:border-slate-500"
          >
            {zoomed ? (
              <ZoomOut className="h-3.5 w-3.5" aria-hidden="true" />
            ) : (
              <ZoomIn className="h-3.5 w-3.5" aria-hidden="true" />
            )}
            <span>Zoom {zoomed ? '2x' : '1x'}</span>
          </button>
        </div>
      </div>

      <div
        ref={trackContainerRef}
        role="slider"
        tabIndex={0}
        aria-label="Posição da reprodução na forma de onda"
        aria-valuemin={0}
        aria-valuemax={Math.round(duration)}
        aria-valuenow={Math.round(currentTime)}
        onClick={handlePointerSeek}
        onKeyDown={handleKeySeek}
        className="relative flex h-24 cursor-pointer items-center gap-[2px] overflow-hidden rounded-lg border border-studio-border bg-studio-card/70 px-2 py-2"
      >
        {waveformLoading ? (
          <div className="flex w-full items-center justify-center gap-2 text-xs text-slate-400">
            <RefreshCw className="h-4 w-4 animate-spin" aria-hidden="true" />
            <span>Calculando forma de onda...</span>
          </div>
        ) : (
          bars.map((amplitude, idx) => {
            const barPos = bars.length > 1 ? idx / (bars.length - 1) : 0;
            const filled = barPos <= progressRatio;
            const heightPercent = Math.max(12, Math.round(amplitude * 100));
            return (
              <span
                key={`${idx}-${heightPercent}`}
                style={{ height: `${heightPercent}%` }}
                className={`min-w-[2px] flex-1 rounded-full transition-colors ${
                  filled ? accent.barFill : 'bg-slate-600/60'
                }`}
              />
            );
          })
        )}
      </div>

      <div className="mt-3 flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={!activeUrl}
            onClick={togglePlayback}
            className="inline-flex items-center gap-2 rounded-lg bg-violet-600 px-3.5 py-2 text-sm font-semibold text-white transition hover:bg-violet-500 disabled:cursor-not-allowed disabled:opacity-40"
          >
            {isPlaying ? (
              <Pause className="h-4 w-4" aria-hidden="true" />
            ) : (
              <Play className="h-4 w-4" aria-hidden="true" />
            )}
            <span>{isPlaying ? 'Pausar' : 'Tocar'}</span>
          </button>
          <span className="text-xs text-slate-400">
            {processedAudioUrl
              ? sourceMode === 'processed'
                ? 'Ouvindo: versão transformada (-14 LUFS)'
                : 'Ouvindo: faixa original'
              : 'Processe a faixa para comparar A/B Original vs. Versão pronta'}
          </span>
        </div>

        <span className="font-mono text-xs text-slate-300">
          {formatSeconds(currentTime)} / {formatSeconds(duration)}
        </span>
      </div>
    </section>
  );
}
