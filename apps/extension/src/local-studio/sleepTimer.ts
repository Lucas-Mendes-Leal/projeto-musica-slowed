export type SleepTimerMode = 'off' | 'duration' | 'end-of-track';

export const SLEEP_TIMER_PRESET_MINUTES = [15, 30, 60] as const;
export const SLEEP_TIMER_MIN_MINUTES = 1;
export const SLEEP_TIMER_MAX_MINUTES = 480;
export const SLEEP_TIMER_FADE_SECONDS = 20;

export interface SleepTimerState {
  readonly mode: SleepTimerMode;
  readonly active: boolean;
  readonly remainingMs: number;
  readonly totalDurationMs: number;
  readonly fadeStarted: boolean;
  readonly updatedAtMs: number;
}

export const EMPTY_SLEEP_TIMER_STATE: SleepTimerState = Object.freeze({
  mode: 'off',
  active: false,
  remainingMs: 0,
  totalDurationMs: 0,
  fadeStarted: false,
  updatedAtMs: 0,
});

export function parseSleepTimerJson(
  raw: string | null | undefined,
  nowMs: number = Date.now(),
): SleepTimerState {
  if (typeof raw !== 'string' || !raw.trim()) {
    return EMPTY_SLEEP_TIMER_STATE;
  }
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return EMPTY_SLEEP_TIMER_STATE;
  }
  if (!parsed || typeof parsed !== 'object') {
    return EMPTY_SLEEP_TIMER_STATE;
  }
  const obj = parsed as Record<string, unknown>;
  const mode: SleepTimerMode =
    obj.mode === 'duration' || obj.mode === 'end-of-track' ? obj.mode : 'off';
  if (mode === 'off') {
    return EMPTY_SLEEP_TIMER_STATE;
  }
  const remainingMs =
    mode === 'duration' &&
    typeof obj.remainingMs === 'number' &&
    Number.isFinite(obj.remainingMs) &&
    obj.remainingMs > 0
      ? Math.round(obj.remainingMs)
      : 0;
  const totalDurationMs =
    mode === 'duration' &&
    typeof obj.totalDurationMs === 'number' &&
    Number.isFinite(obj.totalDurationMs) &&
    obj.totalDurationMs > 0
      ? Math.round(obj.totalDurationMs)
      : 0;
  return {
    mode,
    active: true,
    remainingMs,
    totalDurationMs,
    fadeStarted: mode === 'duration' && Boolean(obj.fadeStarted),
    updatedAtMs: nowMs,
  };
}

export function liveSleepTimerRemainingMs(
  state: SleepTimerState,
  nowMs: number = Date.now(),
): number {
  if (state.mode !== 'duration') return 0;
  if (state.updatedAtMs <= 0) return state.remainingMs;
  const elapsed = Math.max(0, nowMs - state.updatedAtMs);
  return Math.max(0, state.remainingMs - elapsed);
}

export function formatSleepTimerRemaining(remainingMs: number): string {
  const safeMs = Number.isFinite(remainingMs) && remainingMs > 0 ? remainingMs : 0;
  const totalSeconds = Math.ceil(safeMs / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  const mm = String(minutes).padStart(2, '0');
  const ss = String(seconds).padStart(2, '0');
  return hours > 0 ? `${hours}:${mm}:${ss}` : `${mm}:${ss}`;
}

export function parseCustomSleepMinutes(raw: string): number | null {
  const trimmed = raw.trim();
  if (!/^\d+$/.test(trimmed)) return null;
  const parsed = Number(trimmed);
  if (
    !Number.isInteger(parsed) ||
    parsed < SLEEP_TIMER_MIN_MINUTES ||
    parsed > SLEEP_TIMER_MAX_MINUTES
  ) {
    return null;
  }
  return parsed;
}
