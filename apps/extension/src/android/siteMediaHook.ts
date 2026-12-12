import { ANDROID_LATENCY_SECONDS } from '../audio/liveContext.js';

/**
 * Etapa 10.9: o SoundCloud cria o `<audio>` fora da página e já o liga ao AudioContext dele.
 * O navegador só aceita uma ligação (`createMediaElementSource`) por elemento, então o SlowCore
 * não pode criar outra. Este gancho roda antes dos scripts do site (só no app Android) e deixa um
 * ponto de encaixe no meio dessa ligação:
 *
 *   antes:  fonte ─────────────────────────→ site (volume, saída)
 *   depois: fonte → input → [efeitos] → output → site (volume, saída)
 *
 * Só usa a Web Audio API sobre o som que o próprio site já entrega a ela; não toca em DRM.
 */
export const SITE_MEDIA_HOOK_KEY = '__SLOWCORE_SITE_MEDIA__';
export const SITE_MEDIA_EVENT = 'slowcore:site-media';

export interface SharedMediaSource {
  readonly context: BaseAudioContext;
  readonly input: AudioNode;
  readonly output: AudioNode;
}

export interface SiteMediaHook {
  /** Último elemento tocado pelo site, esteja ele na página ou não. */
  getMedia(): HTMLMediaElement | null;
  getSharedSource(media: HTMLMediaElement): SharedMediaSource | null;
}

type HookWindow = Window &
  typeof globalThis & {
    [SITE_MEDIA_HOOK_KEY]?: SiteMediaHook;
    webkitAudioContext?: typeof AudioContext;
  };

export function getSiteMediaHook(win: Window = window): SiteMediaHook | null {
  return (win as HookWindow)[SITE_MEDIA_HOOK_KEY] ?? null;
}

export function installSiteMediaHook(target: Window = window): SiteMediaHook {
  const win = target as HookWindow;
  const installed = win[SITE_MEDIA_HOOK_KEY];
  if (installed) return installed;

  const sources = new WeakMap<HTMLMediaElement, SharedMediaSource>();
  let current: HTMLMediaElement | null = null;

  const announce = (media: HTMLMediaElement): void => {
    current = media;
    win.dispatchEvent(new win.Event(SITE_MEDIA_EVENT));
  };

  const hook: SiteMediaHook = {
    getMedia: () => current,
    getSharedSource: (media) => sources.get(media) ?? null,
  };
  Object.defineProperty(win, SITE_MEDIA_HOOK_KEY, { value: hook });

  const mediaProto = win.HTMLMediaElement.prototype;
  const nativePlay = mediaProto.play;
  mediaProto.play = function play(this: HTMLMediaElement): Promise<void> {
    if (current !== this) announce(this);
    return nativePlay.call(this);
  };

  const NativeContext = win.AudioContext;
  if (typeof NativeContext !== 'function') return hook;

  const nativeCreateSource = NativeContext.prototype.createMediaElementSource;
  NativeContext.prototype.createMediaElementSource = function createMediaElementSource(
    this: AudioContext,
    media: HTMLMediaElement,
  ): MediaElementAudioSourceNode {
    const source = nativeCreateSource.call(this, media);
    const input = this.createGain();
    const output = this.createGain();
    source.connect(input);
    input.connect(output);
    // o site segue usando a "fonte" dele: quem liga e desliga, na verdade, é a nossa saída
    source.connect = output.connect.bind(output) as typeof source.connect;
    source.disconnect = output.disconnect.bind(output) as typeof source.disconnect;
    sources.set(media, { context: this, input, output });
    announce(media);
    return source;
  };

  // Mesma fila de som do resto do app: a padrão (~5 ms) chia com o eco ligado (Etapa 10.6c)
  class SmoothAudioContext extends NativeContext {
    constructor(options?: AudioContextOptions) {
      super({ ...options, latencyHint: ANDROID_LATENCY_SECONDS });
    }
  }
  win.AudioContext = SmoothAudioContext;
  if (win.webkitAudioContext) win.webkitAudioContext = SmoothAudioContext;

  return hook;
}
