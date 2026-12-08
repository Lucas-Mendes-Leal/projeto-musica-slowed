export interface CompatRateCommand {
  readonly action: 'apply' | 'release' | 'status';
  readonly active?: boolean;
  readonly playbackRate?: number;
  readonly preservePitch?: boolean;
}

export interface CompatRateResult {
  readonly installed: boolean;
  readonly speedControlActive: boolean;
  readonly trackedMediaCount: number;
}

/**
 * Executada no mundo MAIN via chrome.scripting.executeScript({ func }).
 * DEVE permanecer 100% autocontida e sincrona: nao pode referenciar
 * helpers ou constantes declarados fora do corpo desta funcao.
 */
export function applyCompatMediaRateInPage(
  command: CompatRateCommand,
): CompatRateResult {
  const globalKey = '__SLOWCORE_COMPAT_MEDIA_HOOK_V1__';

  interface DesiredRateState {
    active: boolean;
    playbackRate: number;
    preservePitch: boolean;
  }

  interface HookState {
    wrappersInstalled: boolean;
    desired: DesiredRateState;
    tracked: Set<HTMLMediaElement>;
    controlled: WeakSet<HTMLMediaElement>;
    listenersAttached: WeakSet<HTMLMediaElement>;
    guardWindows: WeakMap<HTMLMediaElement, { windowStart: number; count: number }>;
    isApplying: boolean;
    syncTimer: number | null;
  }

  interface PitchAwareMediaElement extends HTMLMediaElement {
    webkitPreservesPitch?: boolean;
    mozPreservesPitch?: boolean;
  }

  function shouldControlRate(desired: DesiredRateState): boolean {
    if (!desired.active) {
      return false;
    }
    return Math.abs(desired.playbackRate - 1) > 0.001 || !desired.preservePitch;
  }

  function setMediaPreservesPitch(
    element: HTMLMediaElement,
    preservePitch: boolean,
  ): void {
    const media = element as PitchAwareMediaElement;
    if ('preservesPitch' in media) {
      media.preservesPitch = preservePitch;
    }
    if ('webkitPreservesPitch' in media) {
      media.webkitPreservesPitch = preservePitch;
    }
    if ('mozPreservesPitch' in media) {
      media.mozPreservesPitch = preservePitch;
    }
  }

  function getMediaPreservesPitch(element: HTMLMediaElement): boolean {
    const media = element as PitchAwareMediaElement;
    if (typeof media.preservesPitch === 'boolean') {
      return media.preservesPitch;
    }
    if (typeof media.webkitPreservesPitch === 'boolean') {
      return media.webkitPreservesPitch;
    }
    if (typeof media.mozPreservesPitch === 'boolean') {
      return media.mozPreservesPitch;
    }
    return true;
  }

  function canReapplySafely(state: HookState, media: HTMLMediaElement): boolean {
    const now = Date.now();
    const record = state.guardWindows.get(media);
    if (!record || now - record.windowStart > 1000) {
      state.guardWindows.set(media, { windowStart: now, count: 1 });
      return true;
    }
    if (record.count >= 12) {
      return false;
    }
    record.count += 1;
    return true;
  }

  function isTrackableMedia(candidate: unknown): candidate is HTMLMediaElement {
    if (!candidate || typeof candidate !== 'object') {
      return false;
    }
    if (
      typeof HTMLMediaElement !== 'undefined' &&
      candidate instanceof HTMLMediaElement
    ) {
      return true;
    }
    const maybeMedia = candidate as Partial<HTMLMediaElement>;
    return (
      typeof maybeMedia.play === 'function' &&
      typeof maybeMedia.playbackRate === 'number' &&
      typeof maybeMedia.addEventListener === 'function'
    );
  }

  function applyToElement(state: HookState, media: HTMLMediaElement): void {
    const control = shouldControlRate(state.desired);
    if (control) {
      const pitchMismatch =
        getMediaPreservesPitch(media) !== state.desired.preservePitch;
      const rateMismatch =
        Math.abs(media.playbackRate - state.desired.playbackRate) > 0.001;

      if (!pitchMismatch && !rateMismatch) {
        state.controlled.add(media);
        return;
      }

      state.isApplying = true;
      try {
        setMediaPreservesPitch(media, state.desired.preservePitch);
        media.playbackRate = state.desired.playbackRate;
        state.controlled.add(media);
      } catch {
        // Ignora elementos temporariamente indisponiveis para ajuste de taxa
      } finally {
        state.isApplying = false;
      }
      return;
    }

    if (state.controlled.has(media)) {
      state.isApplying = true;
      try {
        media.playbackRate = 1;
        setMediaPreservesPitch(media, true);
        state.controlled.delete(media);
      } catch {
        // Ignora erro ao restaurar elemento removido
      } finally {
        state.isApplying = false;
      }
    }
  }

  function registerMediaElement(
    state: HookState,
    candidate: unknown,
    applyNow: boolean,
  ): void {
    if (!isTrackableMedia(candidate)) {
      return;
    }

    state.tracked.add(candidate);

    if (!state.listenersAttached.has(candidate)) {
      state.listenersAttached.add(candidate);

      const handleMediaSync = () => {
        if (state.isApplying || !shouldControlRate(state.desired)) {
          return;
        }
        applyToElement(state, candidate);
      };

      const handleRateChange = () => {
        if (state.isApplying || !shouldControlRate(state.desired)) {
          return;
        }
        const pitchMismatch =
          getMediaPreservesPitch(candidate) !== state.desired.preservePitch;
        const rateMismatch =
          Math.abs(candidate.playbackRate - state.desired.playbackRate) > 0.001;
        if ((pitchMismatch || rateMismatch) && canReapplySafely(state, candidate)) {
          applyToElement(state, candidate);
        }
      };

      try {
        candidate.addEventListener('play', handleMediaSync);
        candidate.addEventListener('loadedmetadata', handleMediaSync);
        candidate.addEventListener('ratechange', handleRateChange);
      } catch {
        // Ignora elemento sem suporte completo a eventos
      }
    }

    if (applyNow) {
      applyToElement(state, candidate);
    }
  }

  function scanDomAndShadowRoots(
    root: Document | ShadowRoot,
    depth: number,
    state: HookState,
    applyNow: boolean,
  ): void {
    try {
      const mediaNodes = root.querySelectorAll('audio, video');
      for (let i = 0; i < mediaNodes.length; i += 1) {
        registerMediaElement(state, mediaNodes[i], applyNow);
      }
    } catch {
      // Ignora erro de selecao em arvores restritas
    }

    if (depth >= 8) {
      return;
    }

    try {
      const allNodes = root.querySelectorAll('*');
      for (let i = 0; i < allNodes.length; i += 1) {
        const shadow = allNodes[i]?.shadowRoot;
        if (shadow) {
          scanDomAndShadowRoots(shadow, depth + 1, state, applyNow);
        }
      }
    } catch {
      // Ignora erro ao inspecionar shadow roots
    }
  }

  function pruneEndedDetachedElements(state: HookState): void {
    if (state.tracked.size <= 20) {
      return;
    }
    for (const element of Array.from(state.tracked)) {
      if (!element.isConnected && element.ended) {
        state.tracked.delete(element);
      }
    }
  }

  function installPrototypeHooks(state: HookState): void {
    if (state.wrappersInstalled) {
      return;
    }
    state.wrappersInstalled = true;

    // 1. Descobre elementos <audio>/<video> criados fora do DOM (ex.: Spotify Web)
    if (
      typeof Document !== 'undefined' &&
      Document.prototype &&
      typeof Document.prototype.createElement === 'function'
    ) {
      const origCreateElement = Document.prototype.createElement;
      Document.prototype.createElement = function (
        this: Document,
        tagName: string,
        ...rest: unknown[]
      ) {
        const el = origCreateElement.apply(
          this,
          [tagName, ...rest] as [string, ElementCreationOptions?],
        );
        try {
          if (typeof tagName === 'string') {
            const lower = tagName.toLowerCase();
            if (lower === 'audio' || lower === 'video') {
              registerMediaElement(state, el, shouldControlRate(state.desired));
            }
          }
        } catch {
          // Nunca interferir na criacao nativa de elementos
        }
        return el;
      } as typeof Document.prototype.createElement;
    }

    // 2. Descobre instancias via construtor window.Audio(...)
    if (typeof window !== 'undefined' && typeof window.Audio === 'function') {
      const OrigAudio = window.Audio;
      const WrappedAudio = function (src?: string) {
        const instance =
          src !== undefined ? new OrigAudio(src) : new OrigAudio();
        try {
          registerMediaElement(state, instance, shouldControlRate(state.desired));
        } catch {
          // Ignora falha ao registrar Audio solto
        }
        return instance;
      } as unknown as typeof window.Audio;

      WrappedAudio.prototype = OrigAudio.prototype;
      try {
        Object.setPrototypeOf(WrappedAudio, OrigAudio);
      } catch {
        // Ignora caso o ambiente nao permita ajustar prototipo
      }
      window.Audio = WrappedAudio;
    }

    // 3. Descobre midias soltas quando play() for chamado
    if (
      typeof HTMLMediaElement !== 'undefined' &&
      HTMLMediaElement.prototype &&
      typeof HTMLMediaElement.prototype.play === 'function'
    ) {
      const origPlay = HTMLMediaElement.prototype.play;
      HTMLMediaElement.prototype.play = function (
        this: HTMLMediaElement,
        ...args: unknown[]
      ) {
        try {
          registerMediaElement(state, this, shouldControlRate(state.desired));
        } catch {
          // Ignora erro antes da reproducao
        }
        return origPlay.apply(this, args as []);
      };
    }

    // 4. Descobre midias que ja estavam tocando via leitura de currentTime
    if (typeof HTMLMediaElement !== 'undefined' && HTMLMediaElement.prototype) {
      const timeDesc = Object.getOwnPropertyDescriptor(
        HTMLMediaElement.prototype,
        'currentTime',
      );
      if (timeDesc && timeDesc.configurable && typeof timeDesc.get === 'function') {
        const origGet = timeDesc.get;
        const origSet = timeDesc.set;
        Object.defineProperty(HTMLMediaElement.prototype, 'currentTime', {
          configurable: true,
          enumerable: timeDesc.enumerable ?? true,
          get(this: HTMLMediaElement) {
            try {
              if (state.desired.active && !state.tracked.has(this)) {
                registerMediaElement(state, this, shouldControlRate(state.desired));
              }
            } catch {
              // Nunca interferir na leitura de currentTime
            }
            return origGet.call(this);
          },
          set: origSet,
        });
      }
    }
  }

  const globalRecord = window as unknown as Record<string, HookState | undefined>;
  const existingState = globalRecord[globalKey];

  if (command.action === 'status') {
    if (!existingState) {
      return {
        installed: false,
        speedControlActive: false,
        trackedMediaCount: 0,
      };
    }
    return {
      installed: existingState.wrappersInstalled,
      speedControlActive: shouldControlRate(existingState.desired),
      trackedMediaCount: existingState.tracked.size,
    };
  }

  let state = existingState;
  if (!state) {
    state = {
      wrappersInstalled: false,
      desired: {
        active: false,
        playbackRate: 1,
        preservePitch: true,
      },
      tracked: new Set<HTMLMediaElement>(),
      controlled: new WeakSet<HTMLMediaElement>(),
      listenersAttached: new WeakSet<HTMLMediaElement>(),
      guardWindows: new WeakMap<
        HTMLMediaElement,
        { windowStart: number; count: number }
      >(),
      isApplying: false,
      syncTimer: null,
    };
    globalRecord[globalKey] = state;
  }

  if (command.action === 'release') {
    state.desired = {
      active: false,
      playbackRate: 1,
      preservePitch: true,
    };
    if (state.syncTimer !== null) {
      window.clearInterval(state.syncTimer);
      state.syncTimer = null;
    }
    if (typeof document !== 'undefined') {
      scanDomAndShadowRoots(document, 0, state, false);
    }
    for (const element of state.tracked) {
      applyToElement(state, element);
    }
    return {
      installed: state.wrappersInstalled,
      speedControlActive: false,
      trackedMediaCount: state.tracked.size,
    };
  }

  // command.action === 'apply'
  installPrototypeHooks(state);

  const safeRate =
    typeof command.playbackRate === 'number' && Number.isFinite(command.playbackRate)
      ? Math.min(4, Math.max(0.25, command.playbackRate))
      : 1;

  state.desired = {
    active: Boolean(command.active),
    playbackRate: safeRate,
    preservePitch: command.preservePitch !== false,
  };

  const controlActive = shouldControlRate(state.desired);
  if (typeof document !== 'undefined') {
    scanDomAndShadowRoots(document, 0, state, controlActive);
  }
  pruneEndedDetachedElements(state);
  for (const element of state.tracked) {
    applyToElement(state, element);
  }

  if (controlActive) {
    if (state.syncTimer === null && typeof window.setInterval === 'function') {
      const currentState = state;
      currentState.syncTimer = window.setInterval(() => {
        if (!shouldControlRate(currentState.desired)) {
          return;
        }
        if (typeof document !== 'undefined') {
          scanDomAndShadowRoots(document, 0, currentState, true);
        }
        pruneEndedDetachedElements(currentState);
        for (const element of currentState.tracked) {
          applyToElement(currentState, element);
        }
      }, 1500);
    }
  } else if (state.syncTimer !== null && typeof window.clearInterval === 'function') {
    window.clearInterval(state.syncTimer);
    state.syncTimer = null;
  }

  return {
    installed: state.wrappersInstalled,
    speedControlActive: controlActive,
    trackedMediaCount: state.tracked.size,
  };
}
