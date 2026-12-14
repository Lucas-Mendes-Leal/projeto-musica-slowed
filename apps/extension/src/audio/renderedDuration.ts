import type { AudioSettings } from '@slowcore/audio-presets';
import { computeGraphParameters } from './audioGraph.js';
import { getReverbTailSeconds } from './impulseResponse.js';

export interface RenderedFrameEstimate {
  readonly frameCount: number;
  readonly durationSeconds: number;
  readonly tailSeconds: number;
  readonly effectiveSpeed: number;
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
