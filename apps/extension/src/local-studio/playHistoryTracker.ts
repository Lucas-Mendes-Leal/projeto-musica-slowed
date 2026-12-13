/**
 * Rastreador de reproduções locais no aparelho (Etapa 13.2).
 *
 * Conta uma faixa como ouvida após 30 s de reprodução ativa ou metade da duração
 * (o que for menor), ignorando pausas e saltos manuais (seeks).
 */

export const PLAY_COUNT_THRESHOLD_SECONDS = 30;
export const MAX_ACTIVE_STEP_DELTA_SECONDS = 5;

export function shouldCountLocalPlay(
  elapsedActiveSeconds: number,
  durationSeconds: number,
): boolean {
  if (!Number.isFinite(elapsedActiveSeconds) || elapsedActiveSeconds <= 0) {
    return false;
  }
  const thresholdSeconds =
    Number.isFinite(durationSeconds) && durationSeconds > 0
      ? Math.min(PLAY_COUNT_THRESHOLD_SECONDS, durationSeconds / 2)
      : PLAY_COUNT_THRESHOLD_SECONDS;
  return elapsedActiveSeconds >= thresholdSeconds;
}

export interface PlayTrackerStateSnapshot {
  readonly isPlaying: boolean;
  readonly currentTime: number;
  readonly duration: number;
}

export interface PlayHistoryTracker {
  setActiveTrack(trackId: string | null): void;
  onPlayerState(state: PlayTrackerStateSnapshot): boolean;
  getElapsedActiveSeconds(): number;
}

export function createPlayHistoryTracker(
  onCounted: (trackId: string) => void,
): PlayHistoryTracker {
  let activeTrackId: string | null = null;
  let countedForCurrentTrack = false;
  let accumulatedActiveSeconds = 0;
  let lastPositionSeconds = 0;
  let wasPlaying = false;

  return {
    setActiveTrack(trackId) {
      activeTrackId = typeof trackId === 'string' && trackId.trim() ? trackId.trim() : null;
      countedForCurrentTrack = false;
      accumulatedActiveSeconds = 0;
      lastPositionSeconds = 0;
      wasPlaying = false;
    },

    onPlayerState(state) {
      const safePos =
        Number.isFinite(state.currentTime) && state.currentTime > 0 ? state.currentTime : 0;

      if (!activeTrackId || countedForCurrentTrack) {
        lastPositionSeconds = safePos;
        wasPlaying = Boolean(state.isPlaying);
        return false;
      }

      if (!state.isPlaying) {
        wasPlaying = false;
        lastPositionSeconds = safePos;
        return false;
      }

      if (!wasPlaying) {
        wasPlaying = true;
        lastPositionSeconds = safePos;
        return false;
      }

      const delta = safePos - lastPositionSeconds;
      lastPositionSeconds = safePos;
      if (delta > 0 && delta <= MAX_ACTIVE_STEP_DELTA_SECONDS) {
        accumulatedActiveSeconds += delta;
      }

      if (shouldCountLocalPlay(accumulatedActiveSeconds, state.duration)) {
        countedForCurrentTrack = true;
        onCounted(activeTrackId);
        return true;
      }

      return false;
    },

    getElapsedActiveSeconds() {
      return accumulatedActiveSeconds;
    },
  };
}
