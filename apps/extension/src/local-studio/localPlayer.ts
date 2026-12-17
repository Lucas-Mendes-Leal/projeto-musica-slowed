import {
  getPresetById,
  type AudioSettings,
  type SpectralProfile,
} from '@slowcore/audio-presets';
import { saveWavWithFallback } from '../android/androidBridge.js';
import {
  AudioGraphController,
  computeGraphParameters,
} from '../audio/audioGraph.js';
import { computeNormalizationGainLinear } from '../audio/rainTextures.js';
import { createCrossfadeGuard } from '../audio/peakGuard.js';
import {
  analyzeSpectralProfileFromBuffer,
  estimateBpmFromBuffer,
  extractWaveformPeaks,
  type BpmEstimateResult,
} from '../audio/bpmEstimator.js';
import type { AudioBufferLike } from '../audio/wavEncoder.js';
import {
  EMPTY_LOOP_STATE,
  isLoopEngaged,
  isOutsideSection,
  normalizeSection,
  sanitizeLoopState,
  type LoopSection,
  type LoopState,
} from '../shared/loopRange.js';
import { createLiveAudioContext } from '../audio/liveContext.js';

export const PRELOAD_LEAD_SECONDS = 30;
export const MAX_PREPARED_DURATION_SECONDS = 600;
export const CROSSFADE_MIN_SECONDS = 2;
export const CROSSFADE_MAX_SECONDS = 12;
export const ACTIVE_TICK_INTERVAL_MS = 120;
export const BACKGROUND_TICK_INTERVAL_MS = 500;
export const PLAY_MICRO_FADE_SECONDS = 0.012;
export const STOP_MICRO_FADE_SECONDS = 0.015;
const CROSSFADE_TICK_LEAD_SECONDS = 2;
const RETIRE_CLEANUP_DELAY_MS = 35;
const MAX_RETIRING_DECKS = 4;

interface RetiringDeck {
  readonly source: AudioBufferSourceNode;
  readonly inputGain: GainNode | null;
  readonly graphController: AudioGraphController | null;
  readonly deckGain: GainNode;
  readonly timer: ReturnType<typeof setTimeout>;
}

export interface CrossfadeConfig {
  readonly enabled: boolean;
  readonly durationSeconds: number;
}

export const DEFAULT_CROSSFADE_CONFIG: CrossfadeConfig = {
  enabled: false,
  durationSeconds: 4,
};

export function sanitizeCrossfadeConfig(
  raw: Partial<CrossfadeConfig> | null | undefined,
): CrossfadeConfig {
  const enabled = Boolean(raw?.enabled);
  const rawDuration = raw?.durationSeconds;
  const durationSeconds =
    typeof rawDuration === 'number' && Number.isFinite(rawDuration)
      ? Math.min(CROSSFADE_MAX_SECONDS, Math.max(CROSSFADE_MIN_SECONDS, Math.round(rawDuration)))
      : DEFAULT_CROSSFADE_CONFIG.durationSeconds;
  return { enabled, durationSeconds };
}

export interface PreparedNextTrack {
  readonly id: string;
  readonly buffer: AudioBuffer;
  readonly loudnessLufs?: number | null;
  readonly peakLinear?: number | null;
}

export interface PreparedTransitionEvent {
  readonly id: string;
  readonly crossfaded: boolean;
}

export interface LocalPlayerState {
  readonly isPlaying: boolean;
  readonly currentTime: number;
  readonly duration: number;
  readonly compareOriginal: boolean;
  /** Velocidade que está tocando agora (a barrinha da notificação anda nela). */
  readonly playbackRate?: number;
}

export interface LocalPlayerController {
  loadBuffer(
    buffer: AudioBuffer,
    loudnessLufs?: number | null,
    peakLinear?: number | null,
  ): void;
  applySettings(settings: AudioSettings): void;
  setCompareOriginal(compareOriginal: boolean): void;
  /** Etapa 14.2: nivelamento -14 LUFS antes dos efeitos (+6 dB max). */
  setLoudnessNormalization?(enabled: boolean): void;
  /** Fase 10: "Repetir música" (faixa inteira) ou "Repetir trecho" (o trecho tem precedência). */
  setLoop?(loop: LoopState): void;
  play(): Promise<void>;
  pause(): void;
  seek(seconds: number): void;
  getCurrentTime(): number;
  getState(): LocalPlayerState;
  onStateChange(listener: (state: LocalPlayerState) => void): () => void;
  /** Avisa quando a faixa chega ao fim naturalmente (nao dispara em pausa/troca manual). */
  onEnded?(listener: () => void): () => void;
  /** Etapa 14.1: pre-carrega 1 proxima faixa (~30 s antes do fim) para troca sem silencio. */
  prepareNext?(next: PreparedNextTrack | null): boolean;
  getPreparedNextId?(): string | null;
  setCrossfade?(config: CrossfadeConfig): void;
  onPreparedTransition?(listener: (event: PreparedTransitionEvent) => void): () => void;
  /** Etapa P3.2: alterna cadencia entre 120 ms (tela visivel) e 500 ms (background/aba Playlists). */
  setHighFrequencyProgress?(enabled: boolean): void;
  /** Etapa 14.4: abaixa o volume suavemente e pausa ao terminar o timer. */
  sleepStop?(fadeSeconds?: number): boolean;
  cancelSleepFade?(): boolean;
  /** Etapa P5.1: reduz ou restaura suavemente o ganho de saída durante AudioFocus duck (0..1). */
  setDuck?(gainFactor: number): boolean;
  dispose(): void;
}

export interface LocalExportResult {
  readonly wavBuffer: ArrayBuffer;
  readonly durationSeconds: number;
  readonly peakBeforeNormalization: number;
  readonly peakAfterNormalization: number;
}

export interface LocalStudioAudioAdapter {
  decodeAudioFile(file: File): Promise<AudioBuffer>;
  decodeAudioBuffer?(arrayBuffer: ArrayBuffer): Promise<AudioBuffer>;
  estimateBpm(buffer: AudioBufferLike): BpmEstimateResult;
  analyzeSpectral?(buffer: AudioBufferLike): SpectralProfile | null;
  extractWaveform(buffer: AudioBufferLike, buckets?: number): number[];
  exportWav(buffer: AudioBuffer, settings: AudioSettings): Promise<LocalExportResult>;
  downloadWav(wavBuffer: ArrayBuffer, filename: string): void;
  createPlayer(): LocalPlayerController;
}

export interface BrowserDecodeContextLike {
  readonly state: AudioContextState;
  decodeAudioData(audioData: ArrayBuffer): Promise<AudioBuffer>;
  close?(): Promise<void>;
}

export interface BrowserLocalStudioAdapterOptions {
  readonly createDecodeContext?: () => BrowserDecodeContextLike;
}

interface LocalAudioContextLike extends BaseAudioContext {
  readonly state: AudioContextState;
  resume(): Promise<void>;
  close?(): Promise<void>;
  createBufferSource(): AudioBufferSourceNode;
}

function defaultCreateContext(): LocalAudioContextLike {
  return createLiveAudioContext() as unknown as LocalAudioContextLike;
}

export class LocalAudioPlayer implements LocalPlayerController {
  private readonly createAudioContext: () => LocalAudioContextLike;
  private readonly listeners = new Set<(state: LocalPlayerState) => void>();
  private readonly endedListeners = new Set<() => void>();
  private readonly preparedTransitionListeners = new Set<(event: PreparedTransitionEvent) => void>();

  private context: LocalAudioContextLike | null = null;
  private buffer: AudioBuffer | null = null;
  private activeSource: AudioBufferSourceNode | null = null;
  private inputGain: GainNode | null = null;
  private graphController: AudioGraphController | null = null;
  private deckGain: GainNode | null = null;
  /** Entrada do barramento final (trava da soma do crossfade). */
  private masterLimiter: AudioNode | null = null;
  private masterGuardOutput: AudioNode | null = null;
  private duckGain: GainNode | null = null;
  private duckGainValue = 1;
  private sleepGain: GainNode | null = null;
  private sleepFadeTimer: ReturnType<typeof setTimeout> | null = null;
  private preparedNext: PreparedNextTrack | null = null;
  private crossfade: CrossfadeConfig = DEFAULT_CROSSFADE_CONFIG;
  private loudnessNormalizationEnabled = true;
  private currentLoudnessLufs: number | null = null;
  private currentPeakLinear: number | null = null;
  private fadingOut: {
    readonly source: AudioBufferSourceNode;
    readonly inputGain: GainNode;
    readonly graphController: AudioGraphController;
    readonly gain: GainNode;
    readonly timer: ReturnType<typeof setTimeout>;
  } | null = null;
  private readonly retiringDecks = new Set<RetiringDeck>();
  private tickTimer: ReturnType<typeof setInterval> | null = null;
  private tickIntervalMs = ACTIVE_TICK_INTERVAL_MS;
  private highFrequencyProgress = true;

  private desiredSettings: AudioSettings = getPresetById('slowed-reverb').settings;
  private compareOriginal = false;
  private isPlaying = false;
  private anchorBufferOffset = 0;
  private anchorContextTime = 0;
  private activePlaybackRate = 1;
  private loop: LoopState = EMPTY_LOOP_STATE;
  private disposed = false;

  constructor(createAudioContext: () => LocalAudioContextLike = defaultCreateContext) {
    this.createAudioContext = createAudioContext;
  }

  loadBuffer(
    buffer: AudioBuffer,
    loudnessLufs: number | null = null,
    peakLinear: number | null = null,
  ): void {
    if (this.disposed) return;
    this.pause();
    this.buffer = buffer;
    this.currentLoudnessLufs = loudnessLufs ?? null;
    this.currentPeakLinear = peakLinear ?? null;
    this.anchorBufferOffset = 0;
    this.anchorContextTime = 0;
    this.emitState();
  }

  setLoudnessNormalization(enabled: boolean): void {
    if (this.disposed) return;
    const next = Boolean(enabled);
    if (this.loudnessNormalizationEnabled === next) return;
    this.loudnessNormalizationEnabled = next;
    this.syncInputGain();
  }

  applySettings(settings: AudioSettings): void {
    if (this.disposed) return;
    const currentOffset = this.getCurrentTime();
    this.desiredSettings = computeGraphParameters(settings).settings;

    if (this.isPlaying && this.context && this.activeSource && this.graphController) {
      const effectiveParams = this.getEffectiveParams();
      this.anchorBufferOffset = currentOffset;
      this.anchorContextTime = this.context.currentTime;
      this.activePlaybackRate = effectiveParams.playbackRate;

      this.activeSource.playbackRate.value = effectiveParams.playbackRate;
      this.activeSource.detune.value = effectiveParams.detuneCents;
      this.graphController.applySettings(effectiveParams.settings);
    }

    this.syncInputGain();
    this.emitState();
  }

  setCompareOriginal(compareOriginal: boolean): void {
    if (this.disposed || this.compareOriginal === compareOriginal) {
      return;
    }
    const currentOffset = this.getCurrentTime();
    this.compareOriginal = compareOriginal;

    if (this.isPlaying && this.context && this.activeSource && this.graphController) {
      const effectiveParams = this.getEffectiveParams();
      this.anchorBufferOffset = currentOffset;
      this.anchorContextTime = this.context.currentTime;
      this.activePlaybackRate = effectiveParams.playbackRate;

      this.activeSource.playbackRate.value = effectiveParams.playbackRate;
      this.activeSource.detune.value = effectiveParams.detuneCents;
      this.graphController.applySettings(effectiveParams.settings);
    }

    this.syncInputGain();
    this.emitState();
  }

  /**
   * Fase 10: usa o loop nativo do Web Audio (`source.loop`, `loopStart`, `loopEnd`), com precisão
   * de amostra e sem o fim da faixa disparar (a fila não avança). Ligar o trecho com a música
   * fora dele leva ao início do trecho.
   */
  setLoop(raw: LoopState): void {
    if (this.disposed) return;
    const previousRegion = this.getLoopRegion();
    const currentOffset = this.getCurrentTime();
    this.loop = sanitizeLoopState(raw);
    const region = this.getLoopRegion();

    if (this.isPlaying && this.context && this.activeSource) {
      // re-ancora com a volta antiga antes de trocar a região
      this.anchorBufferOffset = currentOffset;
      this.anchorContextTime = this.context.currentTime;
      this.applyLoopToSource(this.activeSource, region);
      this.syncTickTimerCadence();
    }

    const section = this.getActiveSection();
    const sectionChanged =
      section !== null &&
      (previousRegion?.start !== section.start || previousRegion?.end !== section.end);
    if (section && sectionChanged && isOutsideSection(currentOffset, section)) {
      this.seek(section.start);
      return;
    }
    this.emitState();
  }

  async play(): Promise<void> {
    if (this.disposed || !this.buffer || this.isPlaying) {
      return;
    }

    if (!this.context) {
      this.context = this.createAudioContext();
    }
    if (this.context.state === 'suspended') {
      await this.context.resume().catch(() => undefined);
    }

    if (this.anchorBufferOffset >= Math.max(0, this.buffer.duration - 0.05)) {
      this.anchorBufferOffset = 0;
    }
    const region = this.getLoopRegion();
    if (region && this.anchorBufferOffset >= region.end) {
      this.anchorBufferOffset = region.start;
    }

    this.cancelSleepFade();
    this.startDeck(
      this.buffer,
      this.anchorBufferOffset,
      1,
      0,
      this.currentLoudnessLufs,
      this.currentPeakLinear,
    );
    this.startTickTimer();
    this.emitState();
  }

  pause(): void {
    this.clearSleepFadeTimer();
    this.cleanupFadingOut();
    if (!this.isPlaying) {
      this.resetSleepGain();
      return;
    }
    this.anchorBufferOffset = this.getCurrentTime();
    this.isPlaying = false;
    this.cleanupActivePlayback(true);
    this.resetSleepGain();
    this.emitState();
  }

  sleepStop(fadeSeconds = 20): boolean {
    if (this.disposed) return false;
    this.clearSleepFadeTimer();
    if (!this.isPlaying) {
      this.resetSleepGain();
      return true;
    }
    if (!Number.isFinite(fadeSeconds) || fadeSeconds <= 0) {
      this.pause();
      return true;
    }
    const ctx = this.context;
    const sleepGain = this.sleepGain;
    if (ctx && sleepGain) {
      const now = Number.isFinite(ctx.currentTime) ? ctx.currentTime : 0;
      const currentVal = Number.isFinite(sleepGain.gain.value) ? sleepGain.gain.value : 1;
      sleepGain.gain.cancelScheduledValues?.(now);
      sleepGain.gain.setValueAtTime?.(currentVal, now);
      sleepGain.gain.linearRampToValueAtTime?.(0, now + fadeSeconds);
    }
    this.sleepFadeTimer = setTimeout(() => {
      this.sleepFadeTimer = null;
      this.pause();
    }, Math.round(fadeSeconds * 1000));
    return true;
  }

  cancelSleepFade(): boolean {
    const hadTimer = this.sleepFadeTimer !== null;
    this.clearSleepFadeTimer();
    this.resetSleepGain();
    return hadTimer;
  }

  setDuck(gainFactor: number): boolean {
    if (this.disposed) return false;
    const clamped = Number.isFinite(gainFactor) ? Math.min(1, Math.max(0, gainFactor)) : 1;
    this.duckGainValue = clamped;
    if (this.duckGain && this.context) {
      const now = Number.isFinite(this.context.currentTime) ? this.context.currentTime : 0;
      this.duckGain.gain.cancelScheduledValues?.(now);
      if (typeof this.duckGain.gain.setTargetAtTime === 'function') {
        this.duckGain.gain.setTargetAtTime(clamped, now, 0.04);
      } else {
        this.duckGain.gain.value = clamped;
      }
    }
    return true;
  }

  seek(seconds: number): void {
    if (!this.buffer || this.disposed) {
      return;
    }
    const clamped = Math.min(this.buffer.duration, Math.max(0, seconds));
    const wasPlaying = this.isPlaying;
    if (wasPlaying) {
      this.pause();
    }
    this.anchorBufferOffset = clamped;
    this.emitState();
    if (wasPlaying) {
      void this.play();
    }
  }

  getCurrentTime(): number {
    if (!this.buffer) {
      return 0;
    }
    if (!this.isPlaying || !this.context) {
      return Math.min(this.buffer.duration, Math.max(0, this.anchorBufferOffset));
    }
    const elapsed =
      Math.max(0, this.context.currentTime - this.anchorContextTime) *
      this.activePlaybackRate;
    const position = this.anchorBufferOffset + elapsed;
    const region = this.getLoopRegion();
    if (region && this.anchorBufferOffset < region.end && position >= region.end) {
      // o loop nativo volta ao início da região: a posição dá a volta junto
      const length = region.end - region.start;
      return region.start + ((position - region.end) % length);
    }
    return Math.min(this.buffer.duration, Math.max(0, position));
  }

  getState(): LocalPlayerState {
    return {
      isPlaying: this.isPlaying,
      currentTime: this.getCurrentTime(),
      duration: this.buffer?.duration ?? 0,
      compareOriginal: this.compareOriginal,
      playbackRate: this.getEffectiveParams().playbackRate,
    };
  }

  onStateChange(listener: (state: LocalPlayerState) => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  onEnded(listener: () => void): () => void {
    this.endedListeners.add(listener);
    return () => {
      this.endedListeners.delete(listener);
    };
  }

  prepareNext(next: PreparedNextTrack | null): boolean {
    if (this.disposed) return false;
    if (!next) {
      this.preparedNext = null;
      return true;
    }
    const dur = next.buffer.duration;
    if (!Number.isFinite(dur) || dur <= 0 || dur > MAX_PREPARED_DURATION_SECONDS) {
      this.preparedNext = null;
      if (this.isPlaying) {
        this.syncTickTimerCadence();
      }
      return false;
    }
    this.preparedNext = next;
    if (this.isPlaying) {
      this.syncTickTimerCadence();
    }
    return true;
  }

  getPreparedNextId(): string | null {
    return this.preparedNext?.id ?? null;
  }

  setCrossfade(config: CrossfadeConfig): void {
    if (this.disposed) return;
    this.crossfade = sanitizeCrossfadeConfig(config);
    if (this.isPlaying) {
      this.syncTickTimerCadence();
    }
  }

  setHighFrequencyProgress(enabled: boolean): void {
    if (this.disposed) return;
    const next = Boolean(enabled);
    if (this.highFrequencyProgress === next) return;
    this.highFrequencyProgress = next;
    if (this.isPlaying) {
      this.syncTickTimerCadence();
    }
  }

  onPreparedTransition(listener: (event: PreparedTransitionEvent) => void): () => void {
    this.preparedTransitionListeners.add(listener);
    return () => {
      this.preparedTransitionListeners.delete(listener);
    };
  }

  dispose(): void {
    if (this.disposed) {
      return;
    }
    this.disposed = true;
    this.isPlaying = false;
    this.clearSleepFadeTimer();
    this.preparedNext = null;
    this.cleanupFadingOut();
    this.flushRetiringDecks();
    this.cleanupActivePlayback(false);
    if (this.masterLimiter) {
      try {
        this.masterLimiter.disconnect();
      } catch {
        // Ja desconectado
      }
      this.masterLimiter = null;
    }
    if (this.masterGuardOutput) {
      try {
        this.masterGuardOutput.disconnect();
      } catch {
        // Ja desconectado
      }
      this.masterGuardOutput = null;
    }
    if (this.duckGain) {
      try {
        this.duckGain.disconnect();
      } catch {
        // Ja desconectado
      }
      this.duckGain = null;
    }
    if (this.sleepGain) {
      try {
        this.sleepGain.disconnect();
      } catch {
        // Ja desconectado
      }
      this.sleepGain = null;
    }
    if (this.context && typeof this.context.close === 'function') {
      void this.context.close().catch(() => undefined);
    }
    this.context = null;
    this.buffer = null;
    this.listeners.clear();
    this.endedListeners.clear();
    this.preparedTransitionListeners.clear();
  }

  /** Trecho ligado e válido para a faixa atual, ou `null`. */
  private getActiveSection(): LoopSection | null {
    if (!this.buffer || !this.loop.sectionActive || !this.loop.section) return null;
    return normalizeSection(this.loop.section.start, this.loop.section.end, this.buffer.duration);
  }

  /** Região que repete: o trecho (se ligado) ou a faixa inteira ("Repetir música"). */
  private getLoopRegion(): LoopSection | null {
    const section = this.getActiveSection();
    if (section) return section;
    if (this.buffer && this.loop.repeatTrack && this.buffer.duration > 0) {
      return { start: 0, end: this.buffer.duration };
    }
    return null;
  }

  private applyLoopToSource(source: AudioBufferSourceNode, region: LoopSection | null): void {
    if (region) {
      source.loopStart = region.start;
      source.loopEnd = region.end;
      source.loop = true;
    } else {
      source.loop = false;
    }
  }

  private getEffectiveParams() {
    const effective = this.compareOriginal
      ? getPresetById('normal').settings
      : this.desiredSettings;
    return computeGraphParameters(effective);
  }

  private ensureMasterLimiter(): AudioNode {
    if (this.masterLimiter) {
      return this.masterLimiter;
    }
    const ctx = this.context!;
    const now = Number.isFinite(ctx.currentTime) ? ctx.currentTime : 0;
    const sleepGain = ctx.createGain();
    sleepGain.gain.value = 1;
    sleepGain.gain.setValueAtTime?.(1, now);
    sleepGain.connect(ctx.destination);
    const duckGain = ctx.createGain();
    duckGain.gain.value = this.duckGainValue;
    duckGain.gain.setValueAtTime?.(this.duckGainValue, now);
    // Pendência 18.P1: cada faixa já sai limitada pelo seu AudioGraphController; aqui só
    // a soma das duas no crossfade é travada.
    const guard = createCrossfadeGuard(ctx);
    const limiter = guard.input;
    guard.output.connect(duckGain);
    duckGain.connect(sleepGain);
    this.duckGain = duckGain;
    this.sleepGain = sleepGain;
    this.masterLimiter = limiter;
    this.masterGuardOutput = guard.output;
    return limiter;
  }

  private clearSleepFadeTimer(): void {
    if (this.sleepFadeTimer !== null) {
      clearTimeout(this.sleepFadeTimer);
      this.sleepFadeTimer = null;
    }
  }

  private resetSleepGain(): void {
    if (!this.sleepGain || !this.context) return;
    const now = Number.isFinite(this.context.currentTime) ? this.context.currentTime : 0;
    this.sleepGain.gain.cancelScheduledValues?.(now);
    this.sleepGain.gain.setValueAtTime?.(1, now);
    this.sleepGain.gain.value = 1;
  }

  private computeActiveInputGain(
    loudnessLufs: number | null | undefined,
    peakLinear?: number | null,
  ): number {
    if (this.compareOriginal) return 1;
    return computeNormalizationGainLinear(
      loudnessLufs,
      this.loudnessNormalizationEnabled,
      peakLinear,
    );
  }

  private syncInputGain(): void {
    if (!this.inputGain || !this.context) return;
    const gainValue = this.computeActiveInputGain(
      this.currentLoudnessLufs,
      this.currentPeakLinear,
    );
    const now = Number.isFinite(this.context.currentTime) ? this.context.currentTime : 0;
    this.inputGain.gain.cancelScheduledValues?.(now);
    if (typeof this.inputGain.gain.setTargetAtTime === 'function') {
      this.inputGain.gain.setTargetAtTime(gainValue, now, 0.03);
    } else {
      this.inputGain.gain.value = gainValue;
    }
  }

  private startDeck(
    buffer: AudioBuffer,
    startOffset: number,
    initialGain: number,
    fadeInSeconds: number,
    loudnessLufs: number | null | undefined,
    peakLinear: number | null | undefined,
  ): void {
    const ctx = this.context!;
    const effectiveParams = this.getEffectiveParams();
    const region = this.getLoopRegion();
    const source = ctx.createBufferSource();
    source.buffer = buffer;
    source.playbackRate.value = effectiveParams.playbackRate;
    source.detune.value = effectiveParams.detuneCents;
    this.applyLoopToSource(source, region);

    const now = Number.isFinite(ctx.currentTime) ? ctx.currentTime : 0;
    const inputGain = ctx.createGain();
    const normGain = this.computeActiveInputGain(loudnessLufs, peakLinear);
    inputGain.gain.value = normGain;
    inputGain.gain.setValueAtTime?.(normGain, now);
    source.connect(inputGain);

    const deckGain = ctx.createGain();
    if (fadeInSeconds > 0) {
      deckGain.gain.value = 0;
      deckGain.gain.setValueAtTime?.(0, now);
      deckGain.gain.linearRampToValueAtTime?.(1, now + fadeInSeconds);
    } else if (initialGain > 0 && typeof deckGain.gain.linearRampToValueAtTime === 'function') {
      deckGain.gain.value = 0;
      deckGain.gain.setValueAtTime?.(0, now);
      deckGain.gain.linearRampToValueAtTime(initialGain, now + PLAY_MICRO_FADE_SECONDS);
    } else {
      deckGain.gain.value = initialGain;
      deckGain.gain.setValueAtTime?.(initialGain, now);
    }

    const limiter = this.ensureMasterLimiter();
    deckGain.connect(limiter);

    const controller = new AudioGraphController(
      ctx,
      inputGain,
      deckGain,
      effectiveParams.settings,
    );

    this.activeSource = source;
    this.inputGain = inputGain;
    this.graphController = controller;
    this.deckGain = deckGain;
    this.activePlaybackRate = effectiveParams.playbackRate;
    this.anchorBufferOffset = startOffset;
    this.anchorContextTime = now;
    this.isPlaying = true;

    source.onended = () => {
      if (this.activeSource !== source) {
        return;
      }
      this.handleNaturalEnd();
    };

    source.start(0, startOffset);
  }

  private handleNaturalEnd(): void {
    const next = this.preparedNext;
    if (!this.disposed && next && !isLoopEngaged(this.loop) && this.context) {
      this.preparedNext = null;
      this.cleanupActivePlayback();
      this.buffer = next.buffer;
      this.currentLoudnessLufs = next.loudnessLufs ?? null;
      this.currentPeakLinear = next.peakLinear ?? null;
      this.startDeck(
        next.buffer,
        0,
        1,
        0,
        this.currentLoudnessLufs,
        this.currentPeakLinear,
      );
      this.startTickTimer();
      this.emitState();
      this.emitPreparedTransition({ id: next.id, crossfaded: false });
      return;
    }

    this.cleanupActivePlayback();
    this.anchorBufferOffset = 0;
    this.isPlaying = false;
    this.emitState();
    for (const listener of this.endedListeners) {
      listener();
    }
  }

  private checkCrossfadeTrigger(): void {
    if (
      this.disposed ||
      !this.crossfade.enabled ||
      !this.isPlaying ||
      !this.context ||
      !this.buffer ||
      !this.preparedNext ||
      this.fadingOut ||
      isLoopEngaged(this.loop) ||
      !this.activeSource ||
      !this.graphController ||
      !this.deckGain
    ) {
      return;
    }

    const currentOffset = this.getCurrentTime();
    const rate = Math.max(0.25, this.activePlaybackRate);
    const remainingRealSeconds = (this.buffer.duration - currentOffset) / rate;
    const maxSafeFade = Math.min(
      (this.buffer.duration / rate) * 0.25,
      this.preparedNext.buffer.duration * 0.25,
    );
    const fadeSeconds = Math.min(this.crossfade.durationSeconds, maxSafeFade);
    if (fadeSeconds < 0.5 || remainingRealSeconds > fadeSeconds || remainingRealSeconds <= 0.02) {
      return;
    }

    const outgoingSource = this.activeSource;
    const outgoingInputGain = this.inputGain!;
    const outgoingController = this.graphController;
    const outgoingGain = this.deckGain;

    this.activeSource = null;
    this.inputGain = null;
    this.graphController = null;
    this.deckGain = null;

    outgoingSource.onended = null;
    outgoingController.setSourcePlaying(false);

    const now = Number.isFinite(this.context.currentTime) ? this.context.currentTime : 0;
    outgoingGain.gain.cancelScheduledValues?.(now);
    outgoingGain.gain.setValueAtTime?.(outgoingGain.gain.value, now);
    outgoingGain.gain.linearRampToValueAtTime?.(0, now + fadeSeconds);

    const timer = setTimeout(() => {
      this.cleanupFadingOut();
    }, Math.round((fadeSeconds + 0.15) * 1000));

    this.fadingOut = {
      source: outgoingSource,
      inputGain: outgoingInputGain,
      graphController: outgoingController,
      gain: outgoingGain,
      timer,
    };

    const next = this.preparedNext;
    this.preparedNext = null;
    this.buffer = next.buffer;
    this.currentLoudnessLufs = next.loudnessLufs ?? null;
    this.currentPeakLinear = next.peakLinear ?? null;
    this.startDeck(
      next.buffer,
      0,
      0,
      fadeSeconds,
      this.currentLoudnessLufs,
      this.currentPeakLinear,
    );
    this.startTickTimer();
    this.emitState();
    this.emitPreparedTransition({ id: next.id, crossfaded: true });
  }

  private cleanupFadingOut(): void {
    const fading = this.fadingOut;
    if (!fading) return;
    this.fadingOut = null;
    clearTimeout(fading.timer);
    fading.source.onended = null;
    try {
      fading.source.stop();
    } catch {
      // Ja encerrado
    }
    try {
      fading.source.disconnect();
    } catch {
      // Ja desconectado
    }
    fading.graphController.dispose();
    try {
      fading.inputGain.disconnect();
    } catch {
      // Ja desconectado
    }
    try {
      fading.gain.disconnect();
    } catch {
      // Ja desconectado
    }
  }

  private disposeRetiringDeck(deck: RetiringDeck): void {
    this.retiringDecks.delete(deck);
    clearTimeout(deck.timer);
    deck.source.onended = null;
    try {
      deck.source.stop();
    } catch {
      // Ja encerrado
    }
    try {
      deck.source.disconnect();
    } catch {
      // Ja desconectado
    }
    deck.graphController?.dispose();
    if (deck.inputGain) {
      try {
        deck.inputGain.disconnect();
      } catch {
        // Ja desconectado
      }
    }
    try {
      deck.deckGain.disconnect();
    } catch {
      // Ja desconectado
    }
  }

  private flushRetiringDecks(): void {
    for (const deck of [...this.retiringDecks]) {
      this.disposeRetiringDeck(deck);
    }
  }

  private cleanupActivePlayback(softFade = false): void {
    if (this.tickTimer !== null) {
      clearInterval(this.tickTimer);
      this.tickTimer = null;
    }

    const source = this.activeSource;
    const inputGain = this.inputGain;
    const graphController = this.graphController;
    const deckGain = this.deckGain;
    this.activeSource = null;
    this.inputGain = null;
    this.graphController = null;
    this.deckGain = null;

    if (
      softFade &&
      source &&
      deckGain &&
      this.context &&
      this.context.state === 'running' &&
      typeof deckGain.gain.linearRampToValueAtTime === 'function'
    ) {
      if (this.retiringDecks.size >= MAX_RETIRING_DECKS) {
        const oldest = this.retiringDecks.values().next().value;
        if (oldest) {
          this.disposeRetiringDeck(oldest);
        }
      }
      source.onended = null;
      graphController?.setSourcePlaying(false);
      const now = Number.isFinite(this.context.currentTime) ? this.context.currentTime : 0;
      const currentGain = Number.isFinite(deckGain.gain.value) ? deckGain.gain.value : 1;
      deckGain.gain.cancelScheduledValues?.(now);
      deckGain.gain.setValueAtTime?.(currentGain, now);
      deckGain.gain.linearRampToValueAtTime(0, now + STOP_MICRO_FADE_SECONDS);
      try {
        source.stop(now + STOP_MICRO_FADE_SECONDS);
      } catch {
        // Ja encerrado
      }
      const deck: RetiringDeck = {
        source,
        inputGain,
        graphController,
        deckGain,
        timer: setTimeout(() => {
          this.disposeRetiringDeck(deck);
        }, RETIRE_CLEANUP_DELAY_MS),
      };
      this.retiringDecks.add(deck);
      return;
    }

    if (source) {
      source.onended = null;
      try {
        source.stop();
      } catch {
        // Ja encerrado
      }
      try {
        source.disconnect();
      } catch {
        // Ja desconectado
      }
    }

    if (graphController) {
      graphController.dispose();
    }

    if (inputGain) {
      try {
        inputGain.disconnect();
      } catch {
        // Ja desconectado
      }
    }

    if (deckGain) {
      try {
        deckGain.disconnect();
      } catch {
        // Ja desconectado
      }
    }
  }

  private getDesiredTickIntervalMs(): number {
    if (this.highFrequencyProgress) {
      return ACTIVE_TICK_INTERVAL_MS;
    }
    if (
      this.crossfade.enabled &&
      this.preparedNext &&
      this.buffer &&
      !isLoopEngaged(this.loop)
    ) {
      const rate = Math.max(0.25, this.activePlaybackRate);
      const remainingRealSeconds =
        (this.buffer.duration - this.getCurrentTime()) / rate;
      if (remainingRealSeconds <= this.crossfade.durationSeconds + CROSSFADE_TICK_LEAD_SECONDS) {
        return ACTIVE_TICK_INTERVAL_MS;
      }
    }
    return BACKGROUND_TICK_INTERVAL_MS;
  }

  private syncTickTimerCadence(): void {
    if (!this.isPlaying || this.disposed) {
      return;
    }
    const desired = this.getDesiredTickIntervalMs();
    if (desired !== this.tickIntervalMs || this.tickTimer === null) {
      this.startTickTimer();
    }
  }

  private startTickTimer(): void {
    if (this.tickTimer !== null) {
      clearInterval(this.tickTimer);
    }
    const intervalMs = this.getDesiredTickIntervalMs();
    this.tickIntervalMs = intervalMs;
    this.tickTimer = setInterval(() => {
      if (this.isPlaying) {
        this.checkCrossfadeTrigger();
        this.emitState();
        this.syncTickTimerCadence();
      }
    }, intervalMs);
  }

  private emitPreparedTransition(event: PreparedTransitionEvent): void {
    for (const listener of this.preparedTransitionListeners) {
      listener(event);
    }
  }

  private emitState(): void {
    const snapshot = this.getState();
    for (const listener of this.listeners) {
      listener(snapshot);
    }
  }
}

export function createBrowserLocalStudioAdapter(
  options: BrowserLocalStudioAdapterOptions = {},
): LocalStudioAudioAdapter {
  const createDecodeContext = options.createDecodeContext ?? (() => new AudioContext());
  let sharedDecodeContext: BrowserDecodeContextLike | null = null;

  const getDecodeContext = (): BrowserDecodeContextLike => {
    if (!sharedDecodeContext || sharedDecodeContext.state === 'closed') {
      sharedDecodeContext = createDecodeContext();
    }
    return sharedDecodeContext;
  };

  const decodeAudioBuffer = async (arrayBuffer: ArrayBuffer): Promise<AudioBuffer> => {
    const ctx = getDecodeContext();
    return await ctx.decodeAudioData(arrayBuffer);
  };

  return {
    decodeAudioBuffer,
    async decodeAudioFile(file: File): Promise<AudioBuffer> {
      const arrayBuffer = await file.arrayBuffer();
      return await decodeAudioBuffer(arrayBuffer);
    },
    estimateBpm(buffer: AudioBufferLike): BpmEstimateResult {
      return estimateBpmFromBuffer(buffer);
    },
    analyzeSpectral(buffer: AudioBufferLike): SpectralProfile | null {
      return analyzeSpectralProfileFromBuffer(buffer);
    },
    extractWaveform(buffer: AudioBufferLike, buckets = 120): number[] {
      return extractWaveformPeaks(buffer, buckets);
    },
    async exportWav(
      buffer: AudioBuffer,
      settings: AudioSettings,
    ): Promise<LocalExportResult> {
      const { renderAudioOffline } = await import('../audio/offlineRenderer.js');
      const result = await renderAudioOffline(buffer, settings);
      return {
        wavBuffer: result.wavBuffer,
        durationSeconds: result.durationSeconds,
        peakBeforeNormalization: result.peakBeforeNormalization,
        peakAfterNormalization: result.peakAfterNormalization,
      };
    },
    downloadWav(wavBuffer: ArrayBuffer, filename: string): void {
      saveWavWithFallback(wavBuffer, filename, (buf, outName) => {
        const blob = new Blob([buf], { type: 'audio/wav' });
        const url = URL.createObjectURL(blob);
        const anchor = document.createElement('a');
        anchor.href = url;
        anchor.download = outName;
        document.body.appendChild(anchor);
        anchor.click();
        anchor.remove();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
      });
    },
    createPlayer(): LocalPlayerController {
      return new LocalAudioPlayer();
    },
  };
}
