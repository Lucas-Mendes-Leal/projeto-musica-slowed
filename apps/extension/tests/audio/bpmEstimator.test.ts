import { describe, expect, it } from 'vitest';
import {
  adjustBpmHalfDouble,
  estimateBpmFromBuffer,
  estimateBpmFromChannels,
  extractWaveformPeaks,
} from '../../src/audio/bpmEstimator.js';

function createSyntheticBeatChannels(
  bpm: number,
  durationSeconds: number,
  sampleRate: number,
): [Float32Array, Float32Array] {
  const length = Math.round(durationSeconds * sampleRate);
  const left = new Float32Array(length);
  const right = new Float32Array(length);

  const beatIntervalSamples = (60 / bpm) * sampleRate;
  const hitSamples = Math.round(0.08 * sampleRate);

  for (let beatIndex = 0; ; beatIndex++) {
    const start = Math.round(beatIndex * beatIntervalSamples);
    if (start >= length) break;

    for (let j = 0; j < hitSamples && start + j < length; j++) {
      const t = j / sampleRate;
      const body = Math.sin(2 * Math.PI * 65 * t) * Math.exp(-t / 0.035);
      const click = Math.sin(2 * Math.PI * 320 * t) * Math.exp(-t / 0.008);
      const sample = 0.75 * body + 0.25 * click;
      left[start + j] = sample;
      right[start + j] = sample;
    }
  }

  return [left, right];
}

describe('bpmEstimator', () => {
  it.each([80, 120, 145])(
    'detecta pulso sintetico de %i BPM dentro da margem de +-3 BPM',
    (targetBpm) => {
      const sampleRate = 44100;
      const channels = createSyntheticBeatChannels(targetBpm, 12, sampleRate);
      const result = estimateBpmFromChannels(channels, sampleRate);

      expect(result.bpm).not.toBeNull();
      expect(Math.abs((result.bpm ?? 0) - targetBpm)).toBeLessThanOrEqual(3);
      expect(result.confidence).toBeGreaterThan(0.2);
    },
  );

  it('retorna bpm nulo e confianca zero para silencio ou audio muito curto', () => {
    const silence = [new Float32Array(44100 * 5), new Float32Array(44100 * 5)];
    expect(estimateBpmFromChannels(silence, 44100)).toEqual({
      bpm: null,
      confidence: 0,
    });

    const tooShort = createSyntheticBeatChannels(120, 1.0, 44100);
    expect(estimateBpmFromChannels(tooShort, 44100)).toEqual({
      bpm: null,
      confidence: 0,
    });
  });

  it('ajusta BPM por metade/dobro respeitando o intervalo seguro [40, 240]', () => {
    expect(adjustBpmHalfDouble(128, 0.5)).toBe(64);
    expect(adjustBpmHalfDouble(64, 2)).toBe(128);
    expect(adjustBpmHalfDouble(50, 0.5)).toBe(40);
    expect(adjustBpmHalfDouble(160, 2)).toBe(240);
  });

  it('extrai numero exato de picos normalizados da waveform e funciona com buffer', () => {
    const sampleRate = 44100;
    const [left, right] = createSyntheticBeatChannels(120, 4, sampleRate);
    const buffer = {
      sampleRate,
      numberOfChannels: 2,
      length: left.length,
      getChannelData: (ch: number) => (ch === 0 ? left : right),
    };

    const peaks = extractWaveformPeaks(buffer, 80);
    expect(peaks).toHaveLength(80);
    expect(Math.max(...peaks)).toBe(1);
    for (const p of peaks) {
      expect(p).toBeGreaterThanOrEqual(0);
      expect(p).toBeLessThanOrEqual(1);
    }

    const bpmFromBuffer = estimateBpmFromBuffer(buffer);
    expect(Math.abs((bpmFromBuffer.bpm ?? 0) - 120)).toBeLessThanOrEqual(3);

    const silentBuffer = {
      sampleRate,
      numberOfChannels: 2,
      length: 1000,
      getChannelData: () => new Float32Array(1000),
    };
    expect(extractWaveformPeaks(silentBuffer, 20)).toEqual(new Array(20).fill(0));
  });
});
