/**
 * Rastreador de reproduções locais no aparelho (Etapas 13.2 e 14.6).
 *
 * Conta uma faixa como ouvida após 30 s de reprodução ativa ou metade da duração
 * (o que for menor), além de acumular continuamente os segundos reais ouvidos e
 * o efeito ativo, ignorando pausas e saltos manuais (seeks / loops).
 */

export const PLAY_COUNT_THRESHOLD_SECONDS = 30;
export const MAX_ACTIVE_STEP_DELTA_SECONDS = 5;
export const DEFAULT_LISTENING_FLUSH_SECONDS = 15;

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

export interface ActiveEffectDescriptor {
  readonly effectId: string;
  readonly effectLabel: string;
}

export interface ListeningFlushEvent {
  readonly trackId: string;
  readonly effectId: string;
  readonly effectLabel: string;
  readonly listenedSeconds: number;
  readonly incrementPlayCount: boolean;
}

export interface PlayTrackerOptions {
  readonly onListeningFlush?: (event: ListeningFlushEvent) => void;
  readonly flushIntervalSeconds?: number;
}

export interface PlayTrackerStateSnapshot {
  readonly isPlaying: boolean;
  readonly currentTime: number;
  readonly duration: number;
  readonly playbackRate?: number;
}

export interface PlayHistoryTracker {
  setActiveTrack(trackId: string | null): void;
  setActiveEffect(effect: ActiveEffectDescriptor): void;
  onPlayerState(state: PlayTrackerStateSnapshot): boolean;
  flush(): boolean;
  getElapsedActiveSeconds(): number;
}

const DEFAULT_EFFECT: ActiveEffectDescriptor = {
  effectId: 'original',
  effectLabel: 'Original (sem efeito)',
};

function sanitizeEffect(effect: ActiveEffectDescriptor): ActiveEffectDescriptor {
  const id = effect.effectId.trim();
  const label = effect.effectLabel.trim();
  return {
    effectId: id || DEFAULT_EFFECT.effectId,
    effectLabel: label || DEFAULT_EFFECT.effectLabel,
  };
}

export function createPlayHistoryTracker(
  onCounted: (trackId: string) => void,
  options: PlayTrackerOptions = {},
): PlayHistoryTracker {
  const flushIntervalSeconds =
    typeof options.flushIntervalSeconds === 'number' &&
    Number.isFinite(options.flushIntervalSeconds) &&
    options.flushIntervalSeconds >= 1
      ? options.flushIntervalSeconds
      : DEFAULT_LISTENING_FLUSH_SECONDS;

  let activeTrackId: string | null = null;
  let activeEffect: ActiveEffectDescriptor = DEFAULT_EFFECT;
  let countedForCurrentTrack = false;
  let accumulatedActiveSeconds = 0;
  let pendingFlushSeconds = 0;
  let lastPositionSeconds = 0;
  let wasPlaying = false;

  function emitFlush(incrementPlayCount: boolean, partialCarry: boolean): boolean {
    if (!activeTrackId || !options.onListeningFlush) {
      if (!partialCarry) {
        pendingFlushSeconds = 0;
      }
      return false;
    }

    const wholeSeconds = partialCarry
      ? Math.floor(pendingFlushSeconds)
      : Math.round(pendingFlushSeconds);

    if (wholeSeconds < 1 && !incrementPlayCount) {
      return false;
    }

    if (partialCarry) {
      pendingFlushSeconds = Math.max(0, pendingFlushSeconds - wholeSeconds);
    } else {
      pendingFlushSeconds = 0;
    }

    options.onListeningFlush({
      trackId: activeTrackId,
      effectId: activeEffect.effectId,
      effectLabel: activeEffect.effectLabel,
      listenedSeconds: Math.max(0, wholeSeconds),
      incrementPlayCount,
    });
    return true;
  }

  return {
    setActiveTrack(trackId) {
      emitFlush(false, false);
      activeTrackId = typeof trackId === 'string' && trackId.trim() ? trackId.trim() : null;
      countedForCurrentTrack = false;
      accumulatedActiveSeconds = 0;
      pendingFlushSeconds = 0;
      lastPositionSeconds = 0;
      wasPlaying = false;
    },

    setActiveEffect(effect) {
      const next = sanitizeEffect(effect);
      if (next.effectId === activeEffect.effectId && next.effectLabel === activeEffect.effectLabel) {
        return;
      }
      // Descarrega o tempo acumulado no efeito anterior antes de trocar para o novo
      emitFlush(false, false);
      activeEffect = next;
    },

    onPlayerState(state) {
      const safePos =
        Number.isFinite(state.currentTime) && state.currentTime > 0 ? state.currentTime : 0;

      if (!activeTrackId) {
        lastPositionSeconds = safePos;
        wasPlaying = Boolean(state.isPlaying);
        return false;
      }

      if (!state.isPlaying) {
        if (wasPlaying) {
          emitFlush(false, false);
        }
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

      if (delta <= 0 || delta > MAX_ACTIVE_STEP_DELTA_SECONDS) {
        return false;
      }

      const safeRate =
        typeof state.playbackRate === 'number' && Number.isFinite(state.playbackRate)
          ? Math.min(2.0, Math.max(0.5, state.playbackRate))
          : 1.0;
      pendingFlushSeconds += delta / safeRate;

      if (!countedForCurrentTrack) {
        accumulatedActiveSeconds += delta;
        if (shouldCountLocalPlay(accumulatedActiveSeconds, state.duration)) {
          countedForCurrentTrack = true;
          onCounted(activeTrackId);
          emitFlush(true, true);
          return true;
        }
      }

      if (pendingFlushSeconds >= flushIntervalSeconds) {
        emitFlush(false, true);
      }

      return false;
    },

    flush() {
      return emitFlush(false, false);
    },

    getElapsedActiveSeconds() {
      return accumulatedActiveSeconds;
    },
  };
}
