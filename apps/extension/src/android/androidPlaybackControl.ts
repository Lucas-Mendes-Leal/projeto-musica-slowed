import {
  getAndroidBridge,
  registerAndroidMediaControl,
  unregisterAndroidMediaControl,
  type AndroidBridgeGlobalScope,
  type SlowCoreAndroidMediaControl,
} from './androidBridge.js';

export interface AndroidPlaybackSyncController {
  updateMedia(
    element: HTMLMediaElement | null,
    trackTitle: string | null,
    adPlaying?: boolean,
  ): void;
  /** Fase 10: mostra na notificação se a repetição está ligada. */
  setRepeatState(on: boolean): void;
  dispose(): void;
}

export interface AndroidPlaybackSyncOptions {
  /** Fase 10: botão Repetir da notificação. Devolve false se não deu para mudar. */
  readonly onToggleRepeat?: () => boolean;
}

export function createAndroidPlaybackSync(
  scope: AndroidBridgeGlobalScope = globalThis as unknown as AndroidBridgeGlobalScope,
  options: AndroidPlaybackSyncOptions = {},
): AndroidPlaybackSyncController {
  let currentElement: HTMLMediaElement | null = null;
  let currentTitle = 'SlowCore Studio';
  let currentAdPlaying = false;
  let activeSessionOpened = false;
  let lastRepeatState: boolean | null = null;

  function notifyState(): void {
    const bridge = getAndroidBridge(scope);
    if (!bridge?.notifyPlaybackState || currentAdPlaying) {
      return;
    }
    if (!currentElement) {
      if (activeSessionOpened) {
        activeSessionOpened = false;
        bridge.notifyPlaybackState(false, '');
      }
      return;
    }

    const isPlaying = !currentElement.paused && !currentElement.ended;
    if (isPlaying) {
      activeSessionOpened = true;
      bridge.notifyPlaybackState(true, currentTitle);
    } else if (activeSessionOpened) {
      bridge.notifyPlaybackState(false, currentTitle);
    }
  }

  const onPlay = () => notifyState();
  const onPause = () => notifyState();
  const onEnded = () => {
    const bridge = getAndroidBridge(scope);
    if (activeSessionOpened) {
      activeSessionOpened = false;
      bridge?.notifyPlaybackState?.(false, '');
    }
  };

  function detachElement(element: HTMLMediaElement | null): void {
    if (!element) return;
    element.removeEventListener('play', onPlay);
    element.removeEventListener('playing', onPlay);
    element.removeEventListener('pause', onPause);
    element.removeEventListener('ended', onEnded);
  }

  function attachElement(element: HTMLMediaElement | null): void {
    if (!element) return;
    element.addEventListener('play', onPlay);
    element.addEventListener('playing', onPlay);
    element.addEventListener('pause', onPause);
    element.addEventListener('ended', onEnded);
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
      currentElement.pause();
      try {
        currentElement.currentTime = 0;
      } catch {
        // Ignora streams ao vivo sem seekable time
      }
      activeSessionOpened = false;
      getAndroidBridge(scope)?.notifyPlaybackState?.(false, '');
      return true;
    },
    ...(options.onToggleRepeat
      ? { toggleRepeat: () => options.onToggleRepeat?.() ?? false }
      : {}),
  };

  registerAndroidMediaControl(control, scope);

  return {
    updateMedia(element, trackTitle, adPlaying = false) {
      const resolvedTitle =
        trackTitle && trackTitle.trim().length > 0
          ? trackTitle.trim()
          : 'SlowCore Studio';
      currentTitle = resolvedTitle;
      currentAdPlaying = adPlaying;

      if (currentElement !== element) {
        detachElement(currentElement);
        currentElement = element;
        attachElement(currentElement);
      }

      notifyState();
      // ao voltar a tocar (ex.: troca de aba no app), a notificação recebe o estado de novo
      if (lastRepeatState !== null && activeSessionOpened) {
        getAndroidBridge(scope)?.notifyRepeatState?.(lastRepeatState);
      }
    },
    setRepeatState(on) {
      if (lastRepeatState === on) return;
      lastRepeatState = on;
      getAndroidBridge(scope)?.notifyRepeatState?.(on);
    },
    dispose() {
      detachElement(currentElement);
      currentElement = null;
      if (activeSessionOpened) {
        activeSessionOpened = false;
        getAndroidBridge(scope)?.notifyPlaybackState?.(false, '');
      }
      unregisterAndroidMediaControl(control, scope);
    },
  };
}
