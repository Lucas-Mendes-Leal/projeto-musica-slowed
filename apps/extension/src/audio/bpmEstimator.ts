import { AUDIO_LIMITS } from '@slowcore/audio-presets';
import { extractChannelsFromBuffer, type AudioBufferLike } from './wavEncoder.js';

export interface BpmEstimateResult {
  readonly bpm: number | null;
  readonly confidence: number;
}

const MIN_DURATION_SECONDS = 2;
const SKIP_INTRO_THRESHOLD_SECONDS = 30;
const SKIP_INTRO_RATIO = 0.1;
const MAX_ANALYSIS_SECONDS = 45;
const LOWPASS_CUTOFF_HZ = 180;
const ENVELOPE_HOP_SECONDS = 0.01;
const MIN_SEARCH_BPM = 60;
const MAX_SEARCH_BPM = 200;
const PREFERRED_CENTER_BPM = 118;
const PREFERRED_OCTAVE_SIGMA = 0.55;

function clampBpm(value: number): number {
  return Math.min(AUDIO_LIMITS.bpm.max, Math.max(AUDIO_LIMITS.bpm.min, Math.round(value)));
}

export function adjustBpmHalfDouble(bpm: number, factor: 0.5 | 2): number {
  if (!Number.isFinite(bpm) || bpm <= 0) {
    return AUDIO_LIMITS.bpm.min;
  }
  return clampBpm(bpm * factor);
}

export function estimateBpmFromChannels(
  channels: readonly Float32Array[],
  sampleRate: number,
): BpmEstimateResult {
  if (channels.length < 1 || !Number.isFinite(sampleRate) || sampleRate <= 0) {
    return { bpm: null, confidence: 0 };
  }

  const totalSamples = channels[0]?.length ?? 0;
  if (totalSamples / sampleRate < MIN_DURATION_SECONDS) {
    return { bpm: null, confidence: 0 };
  }

  const startOffset =
    totalSamples / sampleRate > SKIP_INTRO_THRESHOLD_SECONDS
      ? Math.floor(totalSamples * SKIP_INTRO_RATIO)
      : 0;
  const maxSamples = Math.floor(sampleRate * MAX_ANALYSIS_SECONDS);
  const windowLength = Math.min(totalSamples - startOffset, maxSamples);

  if (windowLength / sampleRate < MIN_DURATION_SECONDS) {
    return { bpm: null, confidence: 0 };
  }

  // 1. Downmix mono + filtro passa-baixa para destacar bumbo/pulso
  const numChannels = channels.length;
  const dt = 1 / sampleRate;
  const rc = 1 / (2 * Math.PI * LOWPASS_CUTOFF_HZ);
  const alpha = dt / (rc + dt);

  const hop = Math.max(1, Math.round(sampleRate * ENVELOPE_HOP_SECONDS));
  const envRate = sampleRate / hop;
  const numFrames = Math.floor(windowLength / hop);
  if (numFrames < Math.ceil(envRate * MIN_DURATION_SECONDS)) {
    return { bpm: null, confidence: 0 };
  }

  const energy = new Float32Array(numFrames);
  let lpState = 0;
  let maxSignalAbs = 0;

  for (let frame = 0; frame < numFrames; frame++) {
    let sumSq = 0;
    const baseSample = startOffset + frame * hop;

    for (let s = 0; s < hop; s++) {
      const idx = baseSample + s;
      let monoSample = 0;
      for (let ch = 0; ch < numChannels; ch++) {
        monoSample += channels[ch]?.[idx] ?? 0;
      }
      monoSample /= numChannels;

      const abs = Math.abs(monoSample);
      if (abs > maxSignalAbs) {
        maxSignalAbs = abs;
      }

      lpState += alpha * (monoSample - lpState);
      sumSq += lpState * lpState;
    }

    energy[frame] = Math.sqrt(sumSq / hop);
  }

  if (maxSignalAbs < 1e-4) {
    return { bpm: null, confidence: 0 };
  }

  // 2. Curva de onset retificada menos media local
  const rawOnset = new Float32Array(numFrames);
  let onsetMax = 0;
  for (let i = 1; i < numFrames; i++) {
    const diff = Math.max(0, (energy[i] ?? 0) - (energy[i - 1] ?? 0));
    rawOnset[i] = diff;
    if (diff > onsetMax) {
      onsetMax = diff;
    }
  }

  if (onsetMax <= 1e-8) {
    return { bpm: null, confidence: 0 };
  }

  const onset = new Float32Array(numFrames);
  const halfMeanWindow = 15;
  let onsetEnergySum = 0;

  for (let i = 0; i < numFrames; i++) {
    const start = Math.max(0, i - halfMeanWindow);
    const end = Math.min(numFrames - 1, i + halfMeanWindow);
    let localSum = 0;
    for (let j = start; j <= end; j++) {
      localSum += rawOnset[j] ?? 0;
    }
    const localMean = localSum / (end - start + 1);
    const val = Math.max(0, (rawOnset[i] ?? 0) - localMean);
    onset[i] = val;
    onsetEnergySum += val * val;
  }

  if (onsetEnergySum <= 1e-10) {
    return { bpm: null, confidence: 0 };
  }

  // 3. Autocorrelacao em 60..200 BPM com interpolacao linear e peso perceptual
  let bestBpm = PREFERRED_CENTER_BPM;
  let bestWeightedScore = -1;
  let bestRawCorr = 0;
  let totalRawCorr = 0;
  let candidateCount = 0;

  for (let bpm = MIN_SEARCH_BPM; bpm <= MAX_SEARCH_BPM; bpm++) {
    const lagFloat = (60 * envRate) / bpm;
    const lagFloor = Math.floor(lagFloat);
    const frac = lagFloat - lagFloor;
    const limit = numFrames - lagFloor - 1;
    if (limit <= 10) {
      continue;
    }

    let corrSum = 0;
    for (let i = 0; i < limit; i++) {
      const curr = onset[i] ?? 0;
      const a = onset[i + lagFloor] ?? 0;
      const b = onset[i + lagFloor + 1] ?? 0;
      const delayed = a + (b - a) * frac;
      corrSum += curr * delayed;
    }

    const rawCorr = corrSum / limit;
    const octaveDist = Math.log2(bpm / PREFERRED_CENTER_BPM);
    const weight = Math.exp(-0.5 * (octaveDist / PREFERRED_OCTAVE_SIGMA) ** 2);
    const weightedScore = rawCorr * weight;

    totalRawCorr += rawCorr;
    candidateCount++;

    if (weightedScore > bestWeightedScore) {
      bestWeightedScore = weightedScore;
      bestRawCorr = rawCorr;
      bestBpm = bpm;
    }
  }

  if (candidateCount === 0 || bestRawCorr <= 0) {
    return { bpm: null, confidence: 0 };
  }

  const meanRawCorr = totalRawCorr / candidateCount;
  const peakToMeanRatio = meanRawCorr > 0 ? bestRawCorr / meanRawCorr : 0;
  if (peakToMeanRatio < 1.15) {
    return { bpm: null, confidence: 0 };
  }

  const confidence = Math.min(1, Math.max(0.1, (peakToMeanRatio - 1) / 4));
  return {
    bpm: clampBpm(bestBpm),
    confidence: Math.round(confidence * 100) / 100,
  };
}

export function estimateBpmFromBuffer(buffer: AudioBufferLike): BpmEstimateResult {
  return estimateBpmFromChannels(extractChannelsFromBuffer(buffer), buffer.sampleRate);
}

export function extractWaveformPeaks(
  buffer: AudioBufferLike,
  bucketCount: number = 120,
): number[] {
  const safeCount = Math.max(1, Math.round(bucketCount));
  if (buffer.length <= 0 || buffer.numberOfChannels <= 0) {
    return new Array<number>(safeCount).fill(0);
  }

  const channels = extractChannelsFromBuffer(buffer);
  const rawPeaks = new Array<number>(safeCount).fill(0);
  let globalMax = 0;

  for (let bucket = 0; bucket < safeCount; bucket++) {
    const start = Math.floor((bucket * buffer.length) / safeCount);
    const end = Math.max(
      start + 1,
      Math.floor(((bucket + 1) * buffer.length) / safeCount),
    );
    let bucketPeak = 0;

    for (let ch = 0; ch < channels.length; ch++) {
      const data = channels[ch];
      if (!data) continue;
      for (let i = start; i < end && i < data.length; i++) {
        const abs = Math.abs(data[i] ?? 0);
        if (abs > bucketPeak) {
          bucketPeak = abs;
        }
      }
    }

    rawPeaks[bucket] = bucketPeak;
    if (bucketPeak > globalMax) {
      globalMax = bucketPeak;
    }
  }

  if (globalMax <= 0) {
    return rawPeaks;
  }

  return rawPeaks.map((peak) => Math.round((peak / globalMax) * 1000) / 1000);
}
