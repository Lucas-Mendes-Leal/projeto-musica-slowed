import { Moon, X } from 'lucide-react';
import { useEffect, useState, type FormEvent } from 'react';
import {
  SLEEP_TIMER_MAX_MINUTES,
  SLEEP_TIMER_MIN_MINUTES,
  SLEEP_TIMER_PRESET_MINUTES,
  formatSleepTimerRemaining,
  liveSleepTimerRemainingMs,
  parseCustomSleepMinutes,
  type SleepTimerState,
} from '../sleepTimer';

interface SleepTimerControlProps {
  readonly state: SleepTimerState;
  readonly compact?: boolean;
  readonly onStartMinutes: (minutes: number) => void;
  readonly onStartEndOfTrack: () => void;
  readonly onCancel: () => void;
}

export function SleepTimerControl({
  state,
  compact = false,
  onStartMinutes,
  onStartEndOfTrack,
  onCancel,
}: SleepTimerControlProps) {
  const [expanded, setExpanded] = useState(false);
  const [customMinutesInput, setCustomMinutesInput] = useState('');
  const [nowMs, setNowMs] = useState(() => Date.now());

  useEffect(() => {
    if (state.mode !== 'duration') return;
    setNowMs(Date.now());
    const timer = setInterval(() => {
      setNowMs(Date.now());
    }, 1000);
    return () => clearInterval(timer);
  }, [state]);

  const remainingMs = liveSleepTimerRemainingMs(state, nowMs);
  const formattedRemaining = formatSleepTimerRemaining(remainingMs);
  const totalMinutes =
    state.mode === 'duration' ? Math.round(state.totalDurationMs / 60_000) : -1;

  const statusSummary =
    state.mode === 'duration'
      ? state.fadeStarted
        ? `Abaixando volume · ${formattedRemaining}`
        : `Faltam ${formattedRemaining}`
      : state.mode === 'end-of-track'
        ? 'Pausa no fim desta música'
        : 'Desligado';

  const triggerText =
    state.mode === 'duration'
      ? state.fadeStarted
        ? `Abaixando · ${formattedRemaining}`
        : `Dormir: ${formattedRemaining}`
      : state.mode === 'end-of-track'
        ? 'Dormir: Fim desta música'
        : 'Timer para dormir';

  function handleCustomSubmit(event: FormEvent) {
    event.preventDefault();
    const minutes = parseCustomSleepMinutes(customMinutesInput);
    if (minutes === null) return;
    setCustomMinutesInput('');
    onStartMinutes(minutes);
  }

  return (
    <div className={compact ? 'space-y-2' : 'inline-flex flex-col gap-2'}>
      <button
        type="button"
        onClick={() => setExpanded((prev) => !prev)}
        aria-expanded={expanded}
        aria-label="Timer para dormir"
        className={`inline-flex min-h-[40px] items-center gap-1.5 rounded-xl border px-3 py-2 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 ${
          state.active
            ? 'border-cyan-400/70 bg-cyan-500/15 text-cyan-100'
            : 'border-studio-border bg-studio-bg text-gray-200 hover:border-cyan-400/50 hover:text-white'
        }`}
      >
        <Moon className="h-3.5 w-3.5 text-cyan-300" aria-hidden="true" />
        <span>{triggerText}</span>
      </button>

      {expanded && (
        <section
          aria-label="Configurar timer para dormir"
          className="w-full max-w-md space-y-3 rounded-2xl border border-studio-border bg-studio-card p-3.5 shadow-lg"
        >
          <div className="flex items-center justify-between gap-2">
            <div>
              <h3 className="text-xs font-semibold uppercase tracking-wide text-gray-300">
                Timer para dormir
              </h3>
              <p className="mt-0.5 text-xs text-cyan-200">{statusSummary}</p>
            </div>

            {state.active && (
              <button
                type="button"
                onClick={onCancel}
                className="inline-flex min-h-[40px] items-center gap-1 rounded-xl border border-rose-500/50 bg-rose-500/15 px-3 text-xs font-semibold text-rose-100 transition hover:bg-rose-500/25 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-400"
              >
                <X className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Desligar</span>
              </button>
            )}
          </div>

          <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
            {SLEEP_TIMER_PRESET_MINUTES.map((mins) => {
              const selected = totalMinutes === mins;
              return (
                <button
                  key={mins}
                  type="button"
                  aria-pressed={selected}
                  onClick={() => onStartMinutes(mins)}
                  className={`min-h-[42px] rounded-xl border px-2.5 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 ${
                    selected
                      ? 'border-cyan-400 bg-cyan-500/20 text-cyan-100'
                      : 'border-studio-border bg-studio-bg text-gray-200 hover:border-cyan-400/50'
                  }`}
                >
                  {mins} min
                </button>
              );
            })}

            <button
              type="button"
              aria-pressed={state.mode === 'end-of-track'}
              onClick={onStartEndOfTrack}
              className={`min-h-[42px] rounded-xl border px-2.5 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 ${
                state.mode === 'end-of-track'
                  ? 'border-cyan-400 bg-cyan-500/20 text-cyan-100'
                  : 'border-studio-border bg-studio-bg text-gray-200 hover:border-cyan-400/50'
              }`}
            >
              Fim desta música
            </button>
          </div>

          <form onSubmit={handleCustomSubmit} className="flex items-center gap-2">
            <input
              type="number"
              min={SLEEP_TIMER_MIN_MINUTES}
              max={SLEEP_TIMER_MAX_MINUTES}
              value={customMinutesInput}
              onChange={(e) => setCustomMinutesInput(e.target.value)}
              placeholder="Outro tempo (min)"
              aria-label="Outro tempo em minutos"
              className="min-h-[42px] flex-1 rounded-xl border border-studio-border bg-studio-bg px-3 text-xs text-gray-100 placeholder-gray-500 focus:border-cyan-400 focus:outline-none focus:ring-1 focus:ring-cyan-400"
            />
            <button
              type="submit"
              className="min-h-[42px] rounded-xl border border-studio-border bg-studio-bg px-3.5 text-xs font-semibold text-gray-100 transition hover:border-cyan-400/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400"
            >
              Iniciar
            </button>
          </form>

          <p className="text-[11px] text-gray-400">
            No tempo marcado, o volume abaixa suavemente por 20 s antes de pausar.
          </p>
        </section>
      )}
    </div>
  );
}
