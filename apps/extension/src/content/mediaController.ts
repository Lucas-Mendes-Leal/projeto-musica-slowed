import { getPresetById, type AudioSettings } from '@slowcore/audio-presets';
import {
  AudioGraphController,
  computeGraphParameters,
  type AudioGraphParameters,
} from '../audio/audioGraph.js';
import { createLiveAudioContext } from '../audio/liveContext.js';

export interface MediaAudioContextLike extends BaseAudioContext {
  readonly state: AudioContextState;
  resume(): Promise<void>;
  close?(): Promise<void>;
  createMediaElementSource(mediaElement: HTMLMediaElement): MediaElementAudioSourceNode;
}

export interface MediaControllerOptions {
  readonly createAudioContext?: () => MediaAudioContextLike;
  readonly initialSettings?: Partial<AudioSettings>;
  /**
   * Religar o áudio sozinho só depois de um clique na página (padrão: sim, regra do Chrome).
   * O APK passa `false`: o WebView dele libera áudio sem toque.
   */
  readonly resumeOnlyAfterUserActivation?: boolean;
  /**
   * Etapa 10.9: sites que já ligaram o elemento ao AudioContext deles (SoundCloud no APK).
   * Devolve o ponto de encaixe, `'pending'` se o site ainda não fez a ligação (nunca criar uma
   * antes dele: o site quebraria) ou `null` para o caminho normal.
   */
  readonly resolveSharedSource?: (
    media: HTMLMediaElement,
  ) => SharedMediaSourceLike | 'pending' | null;
}

export interface SharedMediaSourceLike {
  readonly context: BaseAudioContext;
  readonly input: AudioNode;
  readonly output: AudioNode;
}

interface AttachedMediaEntry {
  readonly context: MediaAudioContextLike;
  readonly sourceNode: AudioNode;
  readonly graphController: AudioGraphController;
  /** Contexto do próprio site: ao desligar, devolve a ligação e nunca fecha. */
  readonly shared: SharedMediaSourceLike | null;
}

interface ExtendedMediaElement extends HTMLMediaElement {
  webkitPreservesPitch?: boolean;
}

function setMediaPreservesPitch(
  element: HTMLMediaElement,
  preservePitch: boolean,
): void {
  const media = element as ExtendedMediaElement;
  if ('preservesPitch' in media) {
    media.preservesPitch = preservePitch;
  }
  if ('webkitPreservesPitch' in media) {
    media.webkitPreservesPitch = preservePitch;
  }
}

function getMediaPreservesPitch(element: HTMLMediaElement): boolean {
  const media = element as ExtendedMediaElement;
  if (typeof media.preservesPitch === 'boolean') {
    return media.preservesPitch;
  }
  if (typeof media.webkitPreservesPitch === 'boolean') {
    return media.webkitPreservesPitch;
  }
  return true;
}

function defaultCreateAudioContext(): MediaAudioContextLike {
  return createLiveAudioContext() as unknown as MediaAudioContextLike;
}

export class MediaController {
  private readonly createAudioContext: () => MediaAudioContextLike;
  private readonly mediaRegistry = new WeakMap<HTMLMediaElement, AttachedMediaEntry>();
  private readonly activeEntries = new Set<AttachedMediaEntry>();
  /** Elementos que o navegador não deixou ligar aos efeitos: só velocidade e tom. */
  private readonly refusedMedia = new WeakSet<HTMLMediaElement>();
  private readonly resolveSharedSource: NonNullable<
    MediaControllerOptions['resolveSharedSource']
  >;

  private currentVideo: HTMLMediaElement | null = null;
  private desiredSettings: AudioSettings;
  private adPlaying = false;
  private rateOnlyMode = false;
  private isApplyingRate = false;
  private controllingPlaybackRate = false;
  private disposed = false;
  private readonly resumeOnlyAfterUserActivation: boolean;

  private readonly onPlayListener = () => {
    if (this.disposed) return;
    this.syncCurrentVideo();
    this.resumeCurrentEntryIfNeeded();
  };

  /** Etapa 6.4: pausado ou no fim, o chiado de fita e a chuva param junto com a música. */
  private readonly onPauseListener = () => {
    if (this.disposed || !this.currentVideo) return;
    this.mediaRegistry.get(this.currentVideo)?.graphController.setSourcePlaying(false);
  };

  /** Etapa 6.4: a chuva acompanha na hora o volume (e o mudo) do player. */
  private readonly onVolumeChangeListener = () => {
    if (this.disposed || !this.currentVideo) return;
    this.mediaRegistry
      .get(this.currentVideo)
      ?.graphController.setSourceVolume(readElementVolume(this.currentVideo));
  };

  private readonly onLoadedMetadataListener = () => {
    if (this.disposed) return;
    const params = this.getEffectiveParameters();
    if (this.shouldControlPlaybackRate(params)) {
      this.applyPlaybackRateToCurrentVideo(params);
    }
  };

  private readonly onRateChangeListener = () => {
    if (this.disposed || this.isApplyingRate || !this.currentVideo) return;
    const params = this.getEffectiveParameters();
    if (!this.shouldControlPlaybackRate(params)) {
      return;
    }

    const pitchMismatch =
      getMediaPreservesPitch(this.currentVideo) !== params.preservePitch;
    const rateMismatch =
      Math.abs(this.currentVideo.playbackRate - params.playbackRate) > 0.001;

    if (pitchMismatch || rateMismatch) {
      this.applyPlaybackRateToCurrentVideo(params);
    }
  };

  constructor(options: MediaControllerOptions = {}) {
    this.createAudioContext = options.createAudioContext ?? defaultCreateAudioContext;
    this.resumeOnlyAfterUserActivation = options.resumeOnlyAfterUserActivation ?? true;
    this.resolveSharedSource = options.resolveSharedSource ?? (() => null);
    this.desiredSettings = computeGraphParameters(
      options.initialSettings ?? getPresetById('normal').settings,
    ).settings;
  }

  attachTarget(video: HTMLMediaElement | null): void {
    if (this.disposed || this.currentVideo === video) {
      return;
    }

    this.detachVideoListeners(this.currentVideo);
    this.currentVideo = video;
    this.controllingPlaybackRate = false;

    if (this.currentVideo) {
      this.attachVideoListeners(this.currentVideo);
      this.syncCurrentVideo();
    }
  }

  applySettings(rawSettings: Partial<AudioSettings>): AudioGraphParameters {
    this.desiredSettings = computeGraphParameters(rawSettings).settings;
    if (!this.disposed) {
      this.syncCurrentVideo();
    }
    return this.getEffectiveParameters();
  }

  /** O site acabou de ligar o som dele: tenta encaixar os efeitos agora. */
  refreshSource(): void {
    if (!this.disposed) {
      this.syncCurrentVideo();
    }
  }

  setAdPlaying(adPlaying: boolean): void {
    if (this.adPlaying === adPlaying) {
      return;
    }
    this.adPlaying = adPlaying;
    if (!this.disposed) {
      this.syncCurrentVideo();
    }
  }

  setRateOnlyMode(rateOnlyMode: boolean): void {
    if (this.rateOnlyMode === rateOnlyMode) {
      return;
    }
    this.rateOnlyMode = rateOnlyMode;
    if (!this.disposed) {
      this.syncCurrentVideo();
    }
  }

  async resumeIfSuspended(): Promise<void> {
    if (this.disposed || !this.currentVideo) {
      return;
    }
    const entry = this.mediaRegistry.get(this.currentVideo);
    if (entry && entry.context.state === 'suspended') {
      await entry.context.resume().catch(() => undefined);
    }
  }

  getStatus(): {
    readonly hasVideoElement: boolean;
    readonly adPlaying: boolean;
    readonly audioContextState: AudioContextState | 'uninitialized';
    readonly settings: AudioSettings;
    readonly effectiveParameters: AudioGraphParameters;
    /** Neste player só velocidade e tom funcionam (o site não libera o som para os efeitos). */
    readonly effectsLimited: boolean;
  } {
    const entry = this.currentVideo
      ? this.mediaRegistry.get(this.currentVideo)
      : undefined;

    return {
      hasVideoElement: this.currentVideo !== null,
      adPlaying: this.adPlaying,
      audioContextState: entry ? entry.context.state : 'uninitialized',
      settings: { ...this.desiredSettings },
      effectiveParameters: this.getEffectiveParameters(),
      effectsLimited:
        this.currentVideo !== null && !entry && this.isEffectsLimited(this.currentVideo),
    };
  }

  dispose(): void {
    if (this.disposed) {
      return;
    }
    this.disposed = true;

    this.detachVideoListeners(this.currentVideo);
    this.releasePlaybackRateControl();

    for (const entry of this.activeEntries) {
      entry.graphController.dispose();
      try {
        entry.sourceNode.disconnect();
      } catch {
        // Ignora caso ja desconectado
      }
      if (entry.shared) {
        entry.shared.input.connect(entry.shared.output);
        continue;
      }
      if (typeof entry.context.close === 'function') {
        void entry.context.close().catch(() => undefined);
      }
    }

    this.activeEntries.clear();
    this.currentVideo = null;
  }

  private getEffectiveParameters(): AudioGraphParameters {
    const effective = this.adPlaying
      ? getPresetById('normal').settings
      : this.desiredSettings;
    return computeGraphParameters(effective);
  }

  private attachVideoListeners(video: HTMLMediaElement): void {
    video.addEventListener('play', this.onPlayListener);
    video.addEventListener('pause', this.onPauseListener);
    video.addEventListener('ended', this.onPauseListener);
    video.addEventListener('loadedmetadata', this.onLoadedMetadataListener);
    video.addEventListener('ratechange', this.onRateChangeListener);
    video.addEventListener('volumechange', this.onVolumeChangeListener);
  }

  private detachVideoListeners(video: HTMLMediaElement | null): void {
    if (!video) return;
    video.removeEventListener('play', this.onPlayListener);
    video.removeEventListener('pause', this.onPauseListener);
    video.removeEventListener('ended', this.onPauseListener);
    video.removeEventListener('loadedmetadata', this.onLoadedMetadataListener);
    video.removeEventListener('ratechange', this.onRateChangeListener);
    video.removeEventListener('volumechange', this.onVolumeChangeListener);
  }

  private syncCurrentVideo(): void {
    if (!this.currentVideo) {
      return;
    }

    const params = this.getEffectiveParameters();
    let entry = this.mediaRegistry.get(this.currentVideo);

    if (this.rateOnlyMode) {
      if (entry) {
        entry.graphController.applySettings(getPresetById('normal').settings);
      }
      this.syncPlaybackRate(params);
      return;
    }

    // Anexacao preguiçosa: nunca intercepta o <video> enquanto estiver em bypass inicial
    if (!entry && !params.isBypassed) {
      entry = this.attachEffects(this.currentVideo, params.settings);
    } else if (entry) {
      entry.graphController.applySettings(params.settings);
    }
    // vídeo sem `paused` (mocks) conta como tocando
    entry?.graphController.setSourcePlaying(this.currentVideo.paused !== true);
    entry?.graphController.setSourceVolume(readElementVolume(this.currentVideo));

    if (
      entry &&
      !params.isBypassed &&
      entry.context.state === 'suspended' &&
      this.canAutoResume(this.currentVideo)
    ) {
      void entry.context.resume().catch(() => undefined);
    }

    this.syncPlaybackRate(params);
  }

  private isEffectsLimited(media: HTMLMediaElement): boolean {
    return this.refusedMedia.has(media) || isAudioLockedByOrigin(media);
  }

  /** `undefined` quando ainda não dá (ou nunca dá) para ligar os efeitos: só velocidade e tom. */
  private attachEffects(
    media: HTMLMediaElement,
    settings: AudioSettings,
  ): AttachedMediaEntry | undefined {
    const shared = this.resolveSharedSource(media);
    if (shared === 'pending' || this.isEffectsLimited(media) || hasNoMediaYet(media)) {
      return undefined;
    }

    let entry: AttachedMediaEntry;
    if (shared) {
      const context = shared.context as MediaAudioContextLike;
      shared.input.disconnect();
      entry = {
        context,
        sourceNode: shared.input,
        graphController: new AudioGraphController(
          context,
          shared.input,
          shared.output,
          settings,
        ),
        shared,
      };
    } else {
      const context = this.createAudioContext();
      let sourceNode: MediaElementAudioSourceNode;
      try {
        sourceNode = context.createMediaElementSource(media);
      } catch {
        // o próprio site já ligou este elemento ao som dele
        this.refusedMedia.add(media);
        void context.close?.().catch(() => undefined);
        return undefined;
      }
      entry = {
        context,
        sourceNode,
        graphController: new AudioGraphController(
          context,
          sourceNode,
          context.destination,
          settings,
        ),
        shared: null,
      };
    }
    this.mediaRegistry.set(media, entry);
    this.activeEntries.add(entry);
    return entry;
  }

  private resumeCurrentEntryIfNeeded(): void {
    if (!this.currentVideo) return;
    const params = this.getEffectiveParameters();
    if (params.isBypassed) return;

    const entry = this.mediaRegistry.get(this.currentVideo);
    if (entry && entry.context.state === 'suspended' && this.canAutoResume(this.currentVideo)) {
      void entry.context.resume().catch(() => undefined);
    }
  }

  private canAutoResume(video: HTMLMediaElement): boolean {
    return !this.resumeOnlyAfterUserActivation || pageHasUserActivation(video);
  }

  private shouldControlPlaybackRate(params: AudioGraphParameters): boolean {
    if (params.isBypassed) {
      return false;
    }
    return Math.abs(params.playbackRate - 1) > 0.001 || !params.preservePitch;
  }

  private syncPlaybackRate(params: AudioGraphParameters): void {
    if (this.shouldControlPlaybackRate(params)) {
      this.applyPlaybackRateToCurrentVideo(params);
    } else if (this.controllingPlaybackRate) {
      this.releasePlaybackRateControl();
    }
  }

  private releasePlaybackRateControl(): void {
    if (!this.currentVideo || !this.controllingPlaybackRate) {
      this.controllingPlaybackRate = false;
      return;
    }
    this.isApplyingRate = true;
    try {
      this.currentVideo.playbackRate = 1;
      setMediaPreservesPitch(this.currentVideo, true);
      this.controllingPlaybackRate = false;
    } finally {
      this.isApplyingRate = false;
    }
  }

  private applyPlaybackRateToCurrentVideo(
    params: AudioGraphParameters = this.getEffectiveParameters(),
  ): void {
    if (!this.currentVideo) {
      return;
    }
    this.isApplyingRate = true;
    try {
      this.currentVideo.playbackRate = params.playbackRate;
      setMediaPreservesPitch(this.currentVideo, params.preservePitch);
      this.controllingPlaybackRate = true;
    } finally {
      this.isApplyingRate = false;
    }
  }
}

/**
 * O Chrome só deixa religar o AudioContext depois de um clique/toque na página. Num autoplay
 * sem clique, tentar religar não adianta e deixa o aviso "AudioContext was not allowed to start"
 * na página de erros da extensão; o áudio volta no primeiro clique (`resumeIfSuspended`).
 * Navegadores sem `navigator.userActivation` seguem tentando, como antes.
 */
function pageHasUserActivation(video: HTMLMediaElement): boolean {
  const nav = video.ownerDocument?.defaultView?.navigator as
    | (Navigator & { readonly userActivation?: { readonly hasBeenActive: boolean } })
    | undefined;
  return nav?.userActivation?.hasBeenActive ?? true;
}

/**
 * Arquivo de outro domínio sem CORS (Bandcamp): o navegador entrega silêncio para a Web Audio API.
 * Ligar os efeitos deixaria a música muda; velocidade e tom são do próprio elemento e funcionam.
 */
export function isAudioLockedByOrigin(media: HTMLMediaElement): boolean {
  const source = media.currentSrc || media.src;
  const pageOrigin = media.ownerDocument?.defaultView?.location?.origin;
  if (!source || !pageOrigin || media.crossOrigin !== null) return false;
  try {
    const url = new URL(source);
    return /^https?:$/.test(url.protocol) && url.origin !== pageOrigin;
  } catch {
    return false;
  }
}

/** Sem arquivo escolhido não dá para saber se o som é liberado: espera o "play". */
function hasNoMediaYet(media: HTMLMediaElement): boolean {
  return (
    media.src === '' && media.currentSrc === '' && !media.srcObject && media.readyState === 0
  );
}

/** Volume efetivo do elemento (mudo = 0); mocks sem `volume` contam como volume máximo. */
function readElementVolume(media: HTMLMediaElement): number {
  if (media.muted === true) return 0;
  return typeof media.volume === 'number' && Number.isFinite(media.volume) ? media.volume : 1;
}
