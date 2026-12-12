import {
  getPresetById,
  type AudioSettings,
  type SpectralProfile,
} from '@slowcore/audio-presets';
import { saveWavWithFallback } from '../android/androidBridge.js';
import { AudioGraphController, computeGraphParameters } from '../audio/audioGraph.js';
import {
  analyzeSpectralProfileFromBuffer,
  estimateBpmFromBuffer,
  extractWaveformPeaks,
  type BpmEstimateResult,
} from '../audio/bpmEstimator.js';
import { renderAudioOffline } from '../audio/offlineRenderer.js';
import type { AudioBufferLike } from '../audio/wavEncoder.js';
import {
  EMPTY_LOOP_STATE,
  isOutsideSection,
  normalizeSection,
  sanitizeLoopState,
  type LoopSection,
  type LoopState,
} from '../shared/loopRange.js';
import { createLiveAudioContext } from '../audio/liveContext.js';

export interface LocalPlayerState {
  readonly isPlaying: boolean;
  readonly currentTime: number;
  readonly duration: number;
  readonly compareOriginal: boolean;
  /** Velocidade que está tocando agora (a barrinha da notificação anda nela). */
  readonly playbackRate?: number;
}

export interface LocalPlayerController {
  loadBuffer(buffer: AudioBuffer): void;
  applySettings(settings: AudioSettings): void;
  setCompareOriginal(compareOriginal: boolean): void;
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
  estimateBpm(buffer: AudioBufferLike): BpmEstimateResult;
  analyzeSpectral?(buffer: AudioBufferLike): SpectralProfile | null;
  extractWaveform(buffer: AudioBufferLike, buckets?: number): number[];
  exportWav(buffer: AudioBuffer, settings: AudioSettings): Promise<LocalExportResult>;
  downloadWav(wavBuffer: ArrayBuffer, filename: string): void;
  createPlayer(): LocalPlayerController;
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

  private context: LocalAudioContextLike | null = null;
  private buffer: AudioBuffer | null = null;
  private activeSource: AudioBufferSourceNode | null = null;
  private graphController: AudioGraphController | null = null;
  private tickTimer: ReturnType<typeof setInterval> | null = null;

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

  loadBuffer(buffer: AudioBuffer): void {
    if (this.disposed) return;
    this.pause();
    this.buffer = buffer;
    this.anchorBufferOffset = 0;
    this.anchorContextTime = 0;
    this.emitState();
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

    const effectiveParams = this.getEffectiveParams();
    const source = this.context.createBufferSource();
    source.buffer = this.buffer;
    source.playbackRate.value = effectiveParams.playbackRate;
    source.detune.value = effectiveParams.detuneCents;
    this.applyLoopToSource(source, region);

    const controller = new AudioGraphController(
      this.context,
      source,
      this.context.destination,
      effectiveParams.settings,
    );

    this.activeSource = source;
    this.graphController = controller;
    this.activePlaybackRate = effectiveParams.playbackRate;
    this.anchorContextTime = this.context.currentTime;
    this.isPlaying = true;

    source.onended = () => {
      if (this.activeSource !== source) {
        return;
      }
      this.cleanupActivePlayback();
      this.anchorBufferOffset = 0;
      this.isPlaying = false;
      this.emitState();
      for (const listener of this.endedListeners) {
        listener();
      }
    };

    source.start(0, this.anchorBufferOffset);
    this.startTickTimer();
    this.emitState();
  }

  pause(): void {
    if (!this.isPlaying) {
      return;
    }
    this.anchorBufferOffset = this.getCurrentTime();
    this.isPlaying = false;
    this.cleanupActivePlayback();
    this.emitState();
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

  dispose(): void {
    if (this.disposed) {
      return;
    }
    this.disposed = true;
    this.isPlaying = false;
    this.cleanupActivePlayback();
    if (this.context && typeof this.context.close === 'function') {
      void this.context.close().catch(() => undefined);
    }
    this.context = null;
    this.buffer = null;
    this.listeners.clear();
    this.endedListeners.clear();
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

  private cleanupActivePlayback(): void {
    if (this.tickTimer !== null) {
      clearInterval(this.tickTimer);
      this.tickTimer = null;
    }

    const source = this.activeSource;
    this.activeSource = null;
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

    if (this.graphController) {
      this.graphController.dispose();
      this.graphController = null;
    }
  }

  private startTickTimer(): void {
    if (this.tickTimer !== null) {
      clearInterval(this.tickTimer);
    }
    this.tickTimer = setInterval(() => {
      if (this.isPlaying) {
        this.emitState();
      }
    }, 120);
  }

  private emitState(): void {
    const snapshot = this.getState();
    for (const listener of this.listeners) {
      listener(snapshot);
    }
  }
}

export function createBrowserLocalStudioAdapter(): LocalStudioAudioAdapter {
  return {
    async decodeAudioFile(file: File): Promise<AudioBuffer> {
      const ctx = new AudioContext();
      try {
        const arrayBuffer = await file.arrayBuffer();
        return await ctx.decodeAudioData(arrayBuffer);
      } finally {
        await ctx.close().catch(() => undefined);
      }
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
