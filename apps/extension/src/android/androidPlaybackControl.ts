import {
  getAndroidBridge,
  registerAndroidMediaControl,
  unregisterAndroidMediaControl,
  type AndroidBridgeGlobalScope,
  type SlowCoreAndroidMediaControl,
} from './androidBridge.js';
import { createPlaybackDetailsReporter } from './playbackDetails.js';

/** Eventos do player que mudam a posição, a duração ou a velocidade. */
const DETAIL_EVENTS = ['timeupdate', 'seeked', 'ratechange', 'durationchange'] as const;

/**
 * Etapa 10.9: espera pela próxima faixa antes de fechar a notificação. No Android 15+, sem o
 * serviço de música ligado, o sistema não deixa a faixa seguinte começar com a tela apagada.
 */
export const NEXT_TRACK_GRACE_MS = 20_000;

export interface AndroidPlaybackSyncController {
  updateMedia(
    element: HTMLMediaElement | null,
    trackTitle: string | null,
    adPlaying?: boolean,
    artworkUrl?: string | null,
  ): void;
  /** Fase 10: mostra na notificação se a repetição está ligada. */
  setRepeatState(on: boolean): void;
  /** Fase 11: informa o estado atual do efeito em JSON para a Bolha. */
  setEffectState(json: string): void;
  dispose(): void;
}

export interface AndroidPlaybackSyncOptions {
  /** Fase 10: botão Repetir da notificação. Devolve false se não deu para mudar. */
  readonly onToggleRepeat?: () => boolean;
  /** Fase 11: troca o preset oficial pela Bolha. Devolve false se inválido ou bloqueado. */
  readonly onSetPreset?: (id: string) => boolean;
  /** Fase 11: liga/desliga um ambiente pela Bolha. Devolve false se inválido ou bloqueado. */
  readonly onToggleAmbience?: (id: string) => boolean;
}

export function createAndroidPlaybackSync(
  scope: AndroidBridgeGlobalScope = globalThis as unknown as AndroidBridgeGlobalScope,
  options: AndroidPlaybackSyncOptions = {},
): AndroidPlaybackSyncController {
  let currentElement: HTMLMediaElement | null = null;
  let currentTitle = 'SlowCore Studio';
  let currentAdPlaying = false;
  let currentArtworkUrl: string | null = null;
  let activeSessionOpened = false;
  let lastRepeatState: boolean | null = null;
  let lastEffectState: string | null = null;
  let closeTimer: ReturnType<typeof setTimeout> | null = null;
  let sleepFadeInterval: ReturnType<typeof setInterval> | null = null;
  let sleepFadeSavedVolume: number | null = null;

  function cancelClose(): void {
    if (closeTimer !== null) clearTimeout(closeTimer);
    closeTimer = null;
  }

  function clearSleepFade(restoreVolume: boolean): void {
    if (sleepFadeInterval !== null) {
      clearInterval(sleepFadeInterval);
      sleepFadeInterval = null;
    }
    if (restoreVolume && sleepFadeSavedVolume !== null && currentElement) {
      try {
        currentElement.volume = sleepFadeSavedVolume;
      } catch {
        // Ignora caso o elemento nao permita alterar volume
      }
    }
    sleepFadeSavedVolume = null;
  }

  function closeSession(): void {
    cancelClose();
    if (!activeSessionOpened) return;
    activeSessionOpened = false;
    getAndroidBridge(scope)?.notifyPlaybackState?.(false, '');
  }

  const detailsReporter = createPlaybackDetailsReporter((json) =>
    getAndroidBridge(scope)?.notifyPlaybackDetails?.(json),
  );

  /** Etapa 10.8: barrinha de tempo da notificação (anúncio não conta). */
  function reportDetails(): void {
    if (!currentElement || !activeSessionOpened || currentAdPlaying) return;
    detailsReporter.report({
      playing: !currentElement.paused && !currentElement.ended,
      positionSeconds: currentElement.currentTime,
      durationSeconds: currentElement.duration,
      speed: currentElement.playbackRate,
      artworkUrl: currentArtworkUrl,
    });
  }

  function notifyState(): void {
    const bridge = getAndroidBridge(scope);
    if (!bridge?.notifyPlaybackState || currentAdPlaying) {
      return;
    }
    if (!currentElement) {
      closeSession();
      return;
    }

    const isPlaying = !currentElement.paused && !currentElement.ended;
    const wasOpen = activeSessionOpened;
    if (isPlaying) {
      cancelClose();
      activeSessionOpened = true;
      bridge.notifyPlaybackState(true, currentTitle);
      if (!wasOpen && lastEffectState !== null) {
        bridge.notifyEffectState?.(lastEffectState);
      }
    } else if (activeSessionOpened) {
      bridge.notifyPlaybackState(false, currentTitle);
    }
    reportDetails();
  }

  const onPlay = () => {
    clearSleepFade(true);
    notifyState();
  };
  const onPause = () => {
    clearSleepFade(true);
    notifyState();
  };
  const onEnded = () => {
    clearSleepFade(true);
    getAndroidBridge(scope)?.notifyTrackEnded?.();
    notifyState();
    cancelClose();
    closeTimer = setTimeout(closeSession, NEXT_TRACK_GRACE_MS);
  };

  function detachElement(element: HTMLMediaElement | null): void {
    clearSleepFade(true);
    if (!element) return;
    element.removeEventListener('play', onPlay);
    element.removeEventListener('playing', onPlay);
    element.removeEventListener('pause', onPause);
    element.removeEventListener('emptied', onPause);
    element.removeEventListener('ended', onEnded);
    for (const type of DETAIL_EVENTS) element.removeEventListener(type, reportDetails);
  }

  function attachElement(element: HTMLMediaElement | null): void {
    if (!element) return;
    element.addEventListener('play', onPlay);
    element.addEventListener('playing', onPlay);
    element.addEventListener('pause', onPause);
    // Etapa 10.11: ao sair do app, o YouTube descarrega o vídeo sem mandar "pause"
    element.addEventListener('emptied', onPause);
    element.addEventListener('ended', onEnded);
    for (const type of DETAIL_EVENTS) element.addEventListener(type, reportDetails);
  }

  const control: SlowCoreAndroidMediaControl = {
    play() {
      if (!currentElement) return false;
      void Promise.resolve(currentElement.play()).catch(() => undefined);
      return true;
    },
    pause() {
      if (!currentElement) return false;
      currentElement.pause();
      return true;
    },
    toggle() {
      if (!currentElement) return false;
      if (currentElement.paused || currentElement.ended) {
        void Promise.resolve(currentElement.play()).catch(() => undefined);
      } else {
        currentElement.pause();
      }
      return true;
    },
    stop() {
      if (!currentElement) return false;
      clearSleepFade(true);
      currentElement.pause();
      try {
        currentElement.currentTime = 0;
      } catch {
        // Ignora streams ao vivo sem seekable time
      }
      activeSessionOpened = true;
      closeSession();
      return true;
    },
    sleepStop(fadeSeconds = 20) {
      if (!currentElement) return false;
      clearSleepFade(true);
      if (currentElement.paused || currentElement.ended || !Number.isFinite(fadeSeconds) || fadeSeconds <= 0) {
        currentElement.pause();
        return true;
      }
      const startVolume =
        typeof currentElement.volume === 'number' && Number.isFinite(currentElement.volume)
          ? Math.min(1, Math.max(0, currentElement.volume))
          : 1;
      sleepFadeSavedVolume = startVolume;
      const startMs = Date.now();
      const durationMs = Math.max(100, Math.round(fadeSeconds * 1000));
      const el = currentElement;
      sleepFadeInterval = setInterval(() => {
        if (currentElement !== el || el.paused || el.ended) {
          clearSleepFade(true);
          return;
        }
        const progress = Math.min(1, Math.max(0, (Date.now() - startMs) / durationMs));
        try {
          el.volume = startVolume * (1 - progress);
        } catch {
          // Ignora bloqueios de volume
        }
        if (progress >= 1) {
          el.pause();
          clearSleepFade(true);
        }
      }, 250);
      return true;
    },
    sleepCancel() {
      const wasFading = sleepFadeInterval !== null || sleepFadeSavedVolume !== null;
      clearSleepFade(true);
      return wasFading;
    },
    seekTo(seconds) {
      if (!currentElement || currentAdPlaying || !Number.isFinite(seconds)) return false;
      const { duration } = currentElement;
      if (!Number.isFinite(duration) || duration <= 0) return false;
      currentElement.currentTime = Math.min(duration, Math.max(0, seconds));
      return true;
    },
    ...(options.onToggleRepeat
      ? { toggleRepeat: () => options.onToggleRepeat?.() ?? false }
      : {}),
    ...(options.onSetPreset
      ? { setPreset: (id) => options.onSetPreset?.(id) ?? false }
      : {}),
    ...(options.onToggleAmbience
      ? { toggleAmbience: (id) => options.onToggleAmbience?.(id) ?? false }
      : {}),
  };

  registerAndroidMediaControl(control, scope);

  return {
    updateMedia(element, trackTitle, adPlaying = false, artworkUrl = null) {
      const resolvedTitle =
        trackTitle && trackTitle.trim().length > 0
          ? trackTitle.trim()
          : 'SlowCore Studio';
      currentTitle = resolvedTitle;
      currentAdPlaying = adPlaying;
      currentArtworkUrl = artworkUrl;

      if (currentElement !== element) {
        detachElement(currentElement);
        currentElement = element;
        attachElement(currentElement);
      }

      const wasOpen = activeSessionOpened;
      notifyState();
      // ao voltar a tocar (ex.: troca de aba no app), a notificação e a Bolha recebem o estado de novo
      if (lastRepeatState !== null && activeSessionOpened) {
        getAndroidBridge(scope)?.notifyRepeatState?.(lastRepeatState);
      }
      if (lastEffectState !== null && activeSessionOpened && wasOpen) {
        getAndroidBridge(scope)?.notifyEffectState?.(lastEffectState);
      }
    },
    setRepeatState(on) {
      if (lastRepeatState === on) return;
      lastRepeatState = on;
      getAndroidBridge(scope)?.notifyRepeatState?.(on);
    },
    setEffectState(json) {
      if (lastEffectState === json) return;
      lastEffectState = json;
      getAndroidBridge(scope)?.notifyEffectState?.(json);
    },
    dispose() {
      clearSleepFade(true);
      detachElement(currentElement);
      currentElement = null;
      closeSession();
      unregisterAndroidMediaControl(control, scope);
    },
  };
}
