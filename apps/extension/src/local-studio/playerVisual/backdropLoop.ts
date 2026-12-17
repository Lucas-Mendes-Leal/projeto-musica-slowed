/**
 * Fase 17.2 — motor comum dos fundos animados do Player.
 *
 * Um laço de desenho só, limitado a ~30 quadros por segundo, que só roda quando vale a pena:
 * fundo ligado, música tocando, página visível (app na frente e tela acesa), Player na tela e
 * sem o pedido de "menos movimento" do sistema (Android: "Remover animações").
 */

export const BACKDROP_MAX_FPS = 30;
export const BACKDROP_FRAME_MS = 1000 / BACKDROP_MAX_FPS;
/** Depois de uma pausa longa (ex.: aba em segundo plano), não "pula" a animação para a frente. */
export const BACKDROP_MAX_STEP_MS = 100;

export interface BackdropConditions {
  readonly enabled: boolean;
  readonly playing: boolean;
  readonly pageVisible: boolean;
  readonly onScreen: boolean;
  readonly reducedMotion: boolean;
}

export function shouldAnimateBackdrop(conditions: BackdropConditions): boolean {
  return (
    conditions.enabled &&
    conditions.playing &&
    conditions.pageVisible &&
    conditions.onScreen &&
    !conditions.reducedMotion
  );
}

/**
 * Junta o tempo entre quadros da tela (60/90/120 Hz) e só libera um passo de desenho quando
 * passou o tempo de um quadro a 30 por segundo. Devolve 0 quando ainda não é hora de desenhar.
 */
export function createFrameThrottle(minFrameMs = BACKDROP_FRAME_MS, maxStepMs = BACKDROP_MAX_STEP_MS) {
  let accumulated = 0;
  return {
    next(deltaMs: number): number {
      if (!(deltaMs > 0)) return 0;
      accumulated += deltaMs;
      // folga de 1 ms: telas de 60 Hz entregam ~16,6 ms, e 2 quadros (~33,3 ms) devem bastar
      if (accumulated + 1 < minFrameMs) return 0;
      const step = Math.min(accumulated, maxStepMs);
      accumulated = 0;
      return step;
    },
    reset(): void {
      accumulated = 0;
    },
  };
}

export interface BackdropFrame {
  /** Tempo desde o último desenho, em ms (no máximo {@link BACKDROP_MAX_STEP_MS}). */
  readonly stepMs: number;
  /** Tempo de animação acumulado só enquanto o laço está ativo, em ms. */
  readonly elapsedMs: number;
}

export interface BackdropLoopScheduler {
  readonly requestFrame: (callback: (timeMs: number) => void) => number;
  readonly cancelFrame: (handle: number) => void;
}

export interface BackdropLoop {
  setActive(active: boolean): void;
  isActive(): boolean;
  stop(): void;
}

function defaultScheduler(): BackdropLoopScheduler {
  return {
    requestFrame: (callback) => window.requestAnimationFrame(callback),
    cancelFrame: (handle) => window.cancelAnimationFrame(handle),
  };
}

export function createBackdropLoop(
  onFrame: (frame: BackdropFrame) => void,
  scheduler: BackdropLoopScheduler = defaultScheduler(),
  maxFps = BACKDROP_MAX_FPS,
): BackdropLoop {
  const throttle = createFrameThrottle(1000 / Math.min(BACKDROP_MAX_FPS, Math.max(1, maxFps)));
  let active = false;
  let stopped = false;
  let handle: number | null = null;
  let lastTime: number | null = null;
  let elapsed = 0;

  const tick = (timeMs: number): void => {
    handle = null;
    if (!active || stopped) return;
    if (lastTime !== null) {
      const step = throttle.next(timeMs - lastTime);
      if (step > 0) {
        elapsed += step;
        onFrame({ stepMs: step, elapsedMs: elapsed });
      }
    }
    lastTime = timeMs;
    handle = scheduler.requestFrame(tick);
  };

  return {
    setActive(next: boolean): void {
      if (stopped || next === active) return;
      active = next;
      if (active) {
        lastTime = null;
        throttle.reset();
        handle = scheduler.requestFrame(tick);
      } else if (handle !== null) {
        scheduler.cancelFrame(handle);
        handle = null;
      }
    },
    isActive: () => active && !stopped,
    stop(): void {
      stopped = true;
      active = false;
      if (handle !== null) {
        scheduler.cancelFrame(handle);
        handle = null;
      }
    },
  };
}
