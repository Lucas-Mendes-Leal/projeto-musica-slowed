import { AUDIO_LIMITS, type SpectralProfile } from '@slowcore/audio-presets';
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
const MID_HIGH_CUTOFF_HZ = 3600;
const ENVELOPE_HOP_SECONDS = 0.01;
const MIN_SEARCH_BPM = 60;
const MAX_SEARCH_BPM = 200;
const PREFERRED_CENTER_BPM = 118;
const PREFERRED_OCTAVE_SIGMA = 0.55;
const ONSET_MEAN_HALF_WINDOW = 15;

function computeBandOnset(
  energy: Float32Array,
  numFrames: number,
): { readonly onset: Float32Array; readonly energySum: number } {
  const rawOnset = new Float32Array(numFrames);
  let onsetMax = 0;
  for (let i = 1; i < numFrames; i++) {
    const diff = Math.max(0, (energy[i] ?? 0) - (energy[i - 1] ?? 0));
    rawOnset[i] = diff;
    if (diff > onsetMax) {
      onsetMax = diff;
    }
  }

  const onset = new Float32Array(numFrames);
  if (onsetMax <= 1e-8) {
    return { onset, energySum: 0 };
  }

  let energySum = 0;
  for (let i = 0; i < numFrames; i++) {
    const start = Math.max(0, i - ONSET_MEAN_HALF_WINDOW);
    const end = Math.min(numFrames - 1, i + ONSET_MEAN_HALF_WINDOW);
    let localSum = 0;
    for (let j = start; j <= end; j++) {
      localSum += rawOnset[j] ?? 0;
    }
    const localMean = localSum / (end - start + 1);
    const val = Math.max(0, (rawOnset[i] ?? 0) - localMean);
    onset[i] = val;
    energySum += val * val;
  }

  return { onset, energySum };
}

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

  // 1. Downmix mono + duas bandas de energia: grave (<=180 Hz) e transientes medios (180..3600 Hz)
  const numChannels = channels.length;
  const dt = 1 / sampleRate;
  const rcLow = 1 / (2 * Math.PI * LOWPASS_CUTOFF_HZ);
  const alphaLow = dt / (rcLow + dt);
  const rcMidHigh = 1 / (2 * Math.PI * MID_HIGH_CUTOFF_HZ);
  const alphaMidHigh = dt / (rcMidHigh + dt);

  const hop = Math.max(1, Math.round(sampleRate * ENVELOPE_HOP_SECONDS));
  const envRate = sampleRate / hop;
  const numFrames = Math.floor(windowLength / hop);
  if (numFrames < Math.ceil(envRate * MIN_DURATION_SECONDS)) {
    return { bpm: null, confidence: 0 };
  }

  const lowEnergy = new Float32Array(numFrames);
  const midEnergy = new Float32Array(numFrames);
  let lpLow = 0;
  let lpMidHigh = 0;
  let lowEnergySqSum = 0;
  let midEnergySqSum = 0;
  let maxSignalAbs = 0;

  for (let frame = 0; frame < numFrames; frame++) {
    let lowSumSq = 0;
    let midSumSq = 0;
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

      lpLow += alphaLow * (monoSample - lpLow);
      lpMidHigh += alphaMidHigh * (monoSample - lpMidHigh);
      const midSample = lpMidHigh - lpLow;
      lowSumSq += lpLow * lpLow;
      midSumSq += midSample * midSample;
    }

    const lowRms = Math.sqrt(lowSumSq / hop);
    const midRms = Math.sqrt(midSumSq / hop);
    lowEnergy[frame] = lowRms;
    midEnergy[frame] = midRms;
    lowEnergySqSum += lowRms * lowRms;
    midEnergySqSum += midRms * midRms;
  }

  if (maxSignalAbs < 1e-4) {
    return { bpm: null, confidence: 0 };
  }

  // 2. Curva de onset por banda + combinacao ponderada sem amplificar ruido silencioso
  const lowOnsetBand = computeBandOnset(lowEnergy, numFrames);
  const midOnsetBand = computeBandOnset(midEnergy, numFrames);
  const lowTotalRms = Math.sqrt(lowEnergySqSum / numFrames);
  const midTotalRms = Math.sqrt(midEnergySqSum / numFrames);
  const dominantRms = Math.max(lowTotalRms, midTotalRms);

  const lowActive = lowOnsetBand.energySum > 1e-10 && lowTotalRms >= dominantRms * 0.08;
  const midActive = midOnsetBand.energySum > 1e-10 && midTotalRms >= dominantRms * 0.08;

  if (!lowActive && !midActive) {
    return { bpm: null, confidence: 0 };
  }

  let lowWeight = 0;
  let midWeight = 0;
  if (lowActive && midActive) {
    const lowPower = lowTotalRms * 1.35;
    const midPower = midTotalRms;
    lowWeight = lowPower / (lowPower + midPower);
    midWeight = 1 - lowWeight;
  } else if (lowActive) {
    lowWeight = 1;
  } else {
    midWeight = 1;
  }

  const lowInvRms = lowActive ? 1 / Math.sqrt(lowOnsetBand.energySum / numFrames) : 0;
  const midInvRms = midActive ? 1 / Math.sqrt(midOnsetBand.energySum / numFrames) : 0;
  const onset = new Float32Array(numFrames);
  for (let i = 0; i < numFrames; i++) {
    onset[i] =
      lowWeight * (lowOnsetBand.onset[i] ?? 0) * lowInvRms +
      midWeight * (midOnsetBand.onset[i] ?? 0) * midInvRms;
  }

  // 3. Autocorrelacao em 60..200 BPM com interpolacao linear e peso perceptual
  let bestBpm = PREFERRED_CENTER_BPM;
  let bestWeightedScore = -1;
  let bestRawCorr = 0;
  let totalRawCorr = 0;
  let candidateCount = 0;
  const rawCorrs = new Float32Array(MAX_SEARCH_BPM + 1);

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
    rawCorrs[bpm] = rawCorr;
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

  // Protecao anti-2x e anti-0.5x: evita dobrar baladas e evita dividir faixas rapidas ao meio
  if (bestBpm >= 135) {
    const halfCenter = Math.round(bestBpm / 2);
    let bestHalfBpm = halfCenter;
    let bestHalfCorr = 0;
    const minHalf = Math.max(MIN_SEARCH_BPM, halfCenter - 1);
    const maxHalf = Math.min(MAX_SEARCH_BPM, halfCenter + 1);
    for (let h = minHalf; h <= maxHalf; h++) {
      const candidateCorr = rawCorrs[h] ?? 0;
      if (candidateCorr > bestHalfCorr) {
        bestHalfCorr = candidateCorr;
        bestHalfBpm = h;
      }
    }
    if (bestHalfCorr > bestRawCorr * 1.12) {
      bestBpm = bestHalfBpm;
      bestRawCorr = bestHalfCorr;
    }
  } else if (bestBpm <= 95) {
    const doubleCenter = Math.round(bestBpm * 2);
    if (doubleCenter >= 150 && doubleCenter <= MAX_SEARCH_BPM) {
      let bestDoubleBpm = doubleCenter;
      let bestDoubleCorr = 0;
      const minDouble = Math.max(150, doubleCenter - 1);
      const maxDouble = Math.min(MAX_SEARCH_BPM, doubleCenter + 1);
      for (let d = minDouble; d <= maxDouble; d++) {
        const candidateCorr = rawCorrs[d] ?? 0;
        if (candidateCorr > bestDoubleCorr) {
          bestDoubleCorr = candidateCorr;
          bestDoubleBpm = d;
        }
      }
      if (bestDoubleCorr >= bestRawCorr * 0.92) {
        bestBpm = bestDoubleBpm;
        bestRawCorr = bestDoubleCorr;
      }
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

const SPECTRAL_FFT_SIZE = 2048;
const SPECTRAL_FRAME_COUNT = 24;
const HANN_WINDOW_2048 = (() => {
  const win = new Float32Array(SPECTRAL_FFT_SIZE);
  for (let i = 0; i < SPECTRAL_FFT_SIZE; i++) {
    win[i] = 0.5 * (1 - Math.cos((2 * Math.PI * i) / (SPECTRAL_FFT_SIZE - 1)));
  }
  return win;
})();

function fftInPlaceRadix2(re: Float32Array, im: Float32Array): void {
  const n = re.length;
  for (let i = 1, j = 0; i < n; i++) {
    let bit = n >> 1;
    while ((j & bit) !== 0) {
      j ^= bit;
      bit >>= 1;
    }
    j ^= bit;
    if (i < j) {
      const tmpRe = re[i]!;
      re[i] = re[j]!;
      re[j] = tmpRe;
      const tmpIm = im[i]!;
      im[i] = im[j]!;
      im[j] = tmpIm;
    }
  }

  for (let len = 2; len <= n; len <<= 1) {
    const angle = (-2 * Math.PI) / len;
    const wLenRe = Math.cos(angle);
    const wLenIm = Math.sin(angle);
    const half = len >> 1;

    for (let i = 0; i < n; i += len) {
      let wRe = 1;
      let wIm = 0;
      for (let j = 0; j < half; j++) {
        const evenIdx = i + j;
        const oddIdx = evenIdx + half;
        const oddRe = re[oddIdx]!;
        const oddIm = im[oddIdx]!;
        const tRe = oddRe * wRe - oddIm * wIm;
        const tIm = oddRe * wIm + oddIm * wRe;

        re[oddIdx] = re[evenIdx]! - tRe;
        im[oddIdx] = im[evenIdx]! - tIm;
        re[evenIdx] = re[evenIdx]! + tRe;
        im[evenIdx] = im[evenIdx]! + tIm;

        const nextWRe = wRe * wLenRe - wIm * wLenIm;
        wIm = wRe * wLenIm + wIm * wLenRe;
        wRe = nextWRe;
      }
    }
  }
}

export function analyzeSpectralProfileFromChannels(
  channels: readonly Float32Array[],
  sampleRate: number,
  declaredLength?: number,
): SpectralProfile | null {
  if (channels.length < 1 || !Number.isFinite(sampleRate) || sampleRate <= 0) {
    return null;
  }

  let availableSamples = declaredLength ?? (channels[0]?.length ?? 0);
  for (const ch of channels) {
    availableSamples = Math.min(availableSamples, ch.length);
  }
  if (availableSamples < SPECTRAL_FFT_SIZE) {
    return null;
  }

  const startOffset =
    availableSamples / sampleRate > SKIP_INTRO_THRESHOLD_SECONDS
      ? Math.floor(availableSamples * SKIP_INTRO_RATIO)
      : 0;
  const maxSamples = Math.floor(sampleRate * MAX_ANALYSIS_SECONDS);
  const windowLength = Math.min(availableSamples - startOffset, maxSamples);
  if (windowLength < SPECTRAL_FFT_SIZE) {
    return null;
  }

  const numChannels = channels.length;
  const frameCount = Math.min(
    SPECTRAL_FRAME_COUNT,
    Math.max(1, Math.floor(windowLength / (SPECTRAL_FFT_SIZE / 2))),
  );
  const span = windowLength - SPECTRAL_FFT_SIZE;
  const halfBins = SPECTRAL_FFT_SIZE / 2;
  const binHz = sampleRate / SPECTRAL_FFT_SIZE;

  const re = new Float32Array(SPECTRAL_FFT_SIZE);
  const im = new Float32Array(SPECTRAL_FFT_SIZE);

  let energySqSum = 0;
  let energySampleCount = 0;
  let totalPower = 0;
  let subBassPower = 0;
  let muddinessPower = 0;
  let sibilancePower = 0;
  let magFreqSum = 0;
  let magSum = 0;

  for (let frameIdx = 0; frameIdx < frameCount; frameIdx++) {
    const relStart =
      frameCount > 1
        ? Math.floor((frameIdx * span) / (frameCount - 1))
        : 0;
    const frameStart = startOffset + relStart;

    for (let i = 0; i < SPECTRAL_FFT_SIZE; i++) {
      let mono = 0;
      const samplePos = frameStart + i;
      for (let ch = 0; ch < numChannels; ch++) {
        mono += channels[ch]?.[samplePos] ?? 0;
      }
      mono /= numChannels;
      energySqSum += mono * mono;
      energySampleCount++;
      re[i] = mono * (HANN_WINDOW_2048[i] ?? 1);
      im[i] = 0;
    }

    fftInPlaceRadix2(re, im);

    for (let bin = 1; bin <= halfBins; bin++) {
      const r = re[bin] ?? 0;
      const m = im[bin] ?? 0;
      const p = r * r + m * m;
      const mag = Math.sqrt(p);
      const freq = bin * binHz;

      totalPower += p;
      magFreqSum += freq * mag;
      magSum += mag;

      if (freq >= 20 && freq <= 90) {
        subBassPower += p;
      }
      if (freq >= 150 && freq <= 350) {
        muddinessPower += p;
      }
      if (freq >= 5000 && freq <= 8500) {
        sibilancePower += p;
      }
    }
  }

  const rms =
    energySampleCount > 0 ? Math.sqrt(energySqSum / energySampleCount) : 0;
  if (rms < 1e-4 || totalPower <= 1e-12) {
    return null;
  }

  const toPct = (part: number): number =>
    Math.round(Math.min(100, Math.max(0, (part / totalPower) * 100)) * 100) / 100;
  const brightnessHz =
    magSum > 1e-12 ? Math.round((magFreqSum / magSum) * 10) / 10 : 0;

  return {
    subBassPct: toPct(subBassPower),
    muddinessPct: toPct(muddinessPower),
    sibilancePct: toPct(sibilancePower),
    brightnessHz,
  };
}

export function analyzeSpectralProfileFromBuffer(
  buffer: AudioBufferLike,
): SpectralProfile | null {
  return analyzeSpectralProfileFromChannels(
    extractChannelsFromBuffer(buffer),
    buffer.sampleRate,
    buffer.length,
  );
}

const WAVEFORM_MAX_SAMPLES_PER_BUCKET = 512;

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
    const step = Math.max(1, Math.floor((end - start) / WAVEFORM_MAX_SAMPLES_PER_BUCKET));
    let bucketPeak = 0;

    for (let ch = 0; ch < channels.length; ch++) {
      const data = channels[ch];
      if (!data) continue;
      for (let i = start; i < end && i < data.length; i += step) {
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
