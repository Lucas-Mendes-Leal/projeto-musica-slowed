import type { AudioSettings } from '@slowcore/audio-presets';
import {
  AudioGraphController,
  computeGraphParameters,
  type AudioGraphParameters,
} from './audioGraph.js';
import { getReverbTailSeconds } from './impulseResponse.js';
import { loadRainTexture, measureLoudnessLufs } from './rainTextures.js';
import {
  TARGET_PEAK_LINEAR,
  encodeWavFromAudioBuffer,
  extractChannelsFromBuffer,
  measurePeak,
} from './wavEncoder.js';

export interface RenderedFrameEstimate {
  readonly frameCount: number;
  readonly durationSeconds: number;
  readonly tailSeconds: number;
  readonly effectiveSpeed: number;
}

export interface OfflineRenderOptions {
  readonly normalize?: boolean;
  readonly targetPeakLinear?: number;
  readonly createOfflineContext?: (
    numberOfChannels: number,
    length: number,
    sampleRate: number,
  ) => OfflineAudioContext;
}

export interface OfflineRenderResult {
  readonly renderedBuffer: AudioBuffer;
  readonly wavBuffer: ArrayBuffer;
  readonly durationSeconds: number;
  readonly peakBeforeNormalization: number;
  readonly peakAfterNormalization: number;
  readonly parameters: AudioGraphParameters;
}

export function calculateRenderedFrameCount(
  inputLength: number,
  inputSampleRate: number,
  settings: Partial<AudioSettings>,
  outputSampleRate: number = inputSampleRate,
): RenderedFrameEstimate {
  if (!Number.isFinite(inputLength) || inputLength < 0) {
    throw new RangeError(`Comprimento de entrada inválido: ${String(inputLength)}.`);
  }
  if (!Number.isFinite(inputSampleRate) || inputSampleRate <= 0) {
    throw new RangeError(`Sample rate de entrada inválido: ${String(inputSampleRate)}.`);
  }
  if (!Number.isFinite(outputSampleRate) || outputSampleRate <= 0) {
    throw new RangeError(`Sample rate de saída inválido: ${String(outputSampleRate)}.`);
  }

  const params = computeGraphParameters(settings);
  const effectiveSpeed = params.isBypassed ? 1 : params.playbackRate;
  const tailSeconds =
    !params.isBypassed && params.reverbActive
      ? getReverbTailSeconds(params.settings.reverbRoom)
      : 0;

  const baseDurationSeconds = inputLength / inputSampleRate / effectiveSpeed;
  const durationSeconds = baseDurationSeconds + tailSeconds;
  const frameCount = Math.max(1, Math.ceil(durationSeconds * outputSampleRate));

  return {
    frameCount,
    durationSeconds,
    tailSeconds,
    effectiveSpeed,
  };
}

export async function renderAudioOffline(
  inputBuffer: AudioBuffer,
  settings: Partial<AudioSettings>,
  options: OfflineRenderOptions = {},
): Promise<OfflineRenderResult> {
  const params = computeGraphParameters(settings);
  const outputChannels = params.isBypassed
    ? Math.max(1, inputBuffer.numberOfChannels)
    : Math.max(2, inputBuffer.numberOfChannels);

  const { frameCount, durationSeconds } = calculateRenderedFrameCount(
    inputBuffer.length,
    inputBuffer.sampleRate,
    params.settings,
    inputBuffer.sampleRate,
  );

  const offlineCtx = options.createOfflineContext
    ? options.createOfflineContext(outputChannels, frameCount, inputBuffer.sampleRate)
    : new OfflineAudioContext(outputChannels, frameCount, inputBuffer.sampleRate);

  // Etapa 6.4: a chuva gravada precisa estar carregada antes de renderizar (sem rede no meio).
  const wantsRain = params.rainLevel > 0 || params.stormLevel > 0;
  if (params.rainLevel > 0) await loadRainTexture(offlineCtx, 'rain');
  if (params.stormLevel > 0) await loadRainTexture(offlineCtx, 'storm');

  const source = offlineCtx.createBufferSource();
  source.buffer = inputBuffer;
  source.playbackRate.value = params.playbackRate;
  source.detune.value = params.detuneCents;

  const controller = new AudioGraphController(
    offlineCtx,
    source,
    offlineCtx.destination,
    params.settings,
  );
  if (wantsRain) {
    // Sem tocar ao vivo, a chuva segue o volume médio da música inteira.
    controller.setMusicLoudness(
      measureLoudnessLufs(extractChannelsFromBuffer(inputBuffer), inputBuffer.sampleRate),
    );
  }

  source.start(0);
  let renderedBuffer: AudioBuffer;
  try {
    renderedBuffer = await offlineCtx.startRendering();
  } finally {
    controller.dispose();
  }

  const peakBeforeNormalization = measurePeak(extractChannelsFromBuffer(renderedBuffer));
  const shouldNormalize = options.normalize !== false;
  const targetPeak = options.targetPeakLinear ?? TARGET_PEAK_LINEAR;

  const wavBuffer = encodeWavFromAudioBuffer(renderedBuffer, {
    normalize: shouldNormalize,
    targetPeakLinear: targetPeak,
  });

  const peakAfterNormalization =
    shouldNormalize && peakBeforeNormalization > 0
      ? targetPeak
      : peakBeforeNormalization;

  return {
    renderedBuffer,
    wavBuffer,
    durationSeconds,
    peakBeforeNormalization,
    peakAfterNormalization,
    parameters: params,
  };
}
