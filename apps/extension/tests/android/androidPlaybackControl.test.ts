import { describe, expect, it, vi } from 'vitest';
import type { AndroidBridgeGlobalScope } from '../../src/android/androidBridge';
import { createAndroidPlaybackSync } from '../../src/android/androidPlaybackControl';

function createFakeMediaElement() {
  const listeners = new Map<string, Set<() => void>>();
  const el = {
    paused: false,
    ended: false,
    currentTime: 10,
    duration: 180,
    playbackRate: 0.85,
    volume: 0.8,
    play: vi.fn(async () => {
      el.paused = false;
    }),
    pause: vi.fn(() => {
      el.paused = true;
    }),
    addEventListener: vi.fn((type: string, cb: () => void) => {
      const set = listeners.get(type) ?? new Set();
      set.add(cb);
      listeners.set(type, set);
    }),
    removeEventListener: vi.fn((type: string, cb: () => void) => {
      listeners.get(type)?.delete(cb);
    }),
    emit(type: string) {
      for (const cb of listeners.get(type) ?? []) {
        cb();
      }
    },
  };
  return el;
}

describe('androidPlaybackControl · sleepStop / sleepCancel (Etapa 14.4)', () => {
  it('abaixa o volume do SoundCloud/WebView por 20 s, pausa e restaura o volume original', () => {
    vi.useFakeTimers();
    const notifyTrackEnded = vi.fn(() => true);
    const scope = {
      SlowCoreAndroid: {
        notifyPlaybackState: vi.fn(),
        notifyPlaybackDetails: vi.fn(),
        notifyTrackEnded,
      },
    } as unknown as AndroidBridgeGlobalScope;

    try {
      const sync = createAndroidPlaybackSync(scope);
      const media = createFakeMediaElement();
      sync.updateMedia(media as unknown as HTMLMediaElement, 'Faixa Web');

      const control = scope.__SLOWCORE_ANDROID_CONTROL__!;
      expect(control.sleepStop?.(20)).toBe(true);

      vi.advanceTimersByTime(10_000);
      expect(media.volume).toBeLessThan(0.5);
      expect(media.volume).toBeGreaterThan(0.2);
      expect(media.pause).not.toHaveBeenCalled();

      // Cancelar durante o fade restaura o volume original sem pausar
      expect(control.sleepCancel?.()).toBe(true);
      expect(media.volume).toBe(0.8);
      expect(media.pause).not.toHaveBeenCalled();

      // Novo sleepStop completo: abaixa até pausar e devolve o volume original ao final
      expect(control.sleepStop?.(4)).toBe(true);
      vi.advanceTimersByTime(4_500);
      expect(media.pause).toHaveBeenCalledTimes(1);
      expect(media.volume).toBe(0.8);

      // Fim natural avisa o serviço para "Fim desta música"
      media.emit('ended');
      expect(notifyTrackEnded).toHaveBeenCalledTimes(1);

      sync.dispose();
    } finally {
      vi.useRealTimers();
    }
  });
});
