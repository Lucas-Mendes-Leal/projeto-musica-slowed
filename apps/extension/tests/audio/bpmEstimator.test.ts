import { describe, expect, it } from 'vitest';
import {
  adjustBpmHalfDouble,
  analyzeSpectralProfileFromChannels,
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

  it('evita dobrar balada lenta (72 BPM com colcheias fracas) mantendo 145 BPM uniforme', () => {
    const sampleRate = 44100;
    const duration = 12;
    const length = sampleRate * duration;
    const left = new Float32Array(length);
    const right = new Float32Array(length);

    // Pulso forte em 72 BPM + subdivisao fraca no meio do tempo (144 BPM aparente)
    const halfIntervalSamples = (60 / 144) * sampleRate;
    const hitSamples = Math.round(0.08 * sampleRate);
    for (let hitIdx = 0; ; hitIdx++) {
      const start = Math.round(hitIdx * halfIntervalSamples);
      if (start >= length) break;
      const amp = hitIdx % 2 === 0 ? 0.9 : 0.22;
      for (let j = 0; j < hitSamples && start + j < length; j++) {
        const t = j / sampleRate;
        const sample =
          amp *
          (0.75 * Math.sin(2 * Math.PI * 65 * t) * Math.exp(-t / 0.035) +
            0.25 * Math.sin(2 * Math.PI * 320 * t) * Math.exp(-t / 0.008));
        left[start + j] = sample;
        right[start + j] = sample;
      }
    }

    const ballad = estimateBpmFromChannels([left, right], sampleRate);
    expect(ballad.bpm).not.toBeNull();
    expect(Math.abs((ballad.bpm ?? 0) - 72)).toBeLessThanOrEqual(3);

    const fastUniform = estimateBpmFromChannels(
      createSyntheticBeatChannels(145, 12, sampleRate),
      sampleRate,
    );
    expect(fastUniform.bpm).not.toBeNull();
    expect(Math.abs((fastUniform.bpm ?? 0) - 145)).toBeLessThanOrEqual(3);
  });

  it('mede perfil espectral diferenciando faixa subgrave pesada de faixa aguda sibilante', () => {
    const sr = 44100;
    const n = sr * 3;
    const subL = new Float32Array(n);
    const brightL = new Float32Array(n);
    for (let i = 0; i < n; i++) {
      const t = i / sr;
      subL[i] = 0.55 * Math.sin(2 * Math.PI * 55 * t) + 0.08 * Math.sin(2 * Math.PI * 440 * t);
      brightL[i] = 0.35 * Math.sin(2 * Math.PI * 6200 * t) + 0.25 * Math.sin(2 * Math.PI * 1000 * t);
    }

    const subProfile = analyzeSpectralProfileFromChannels([subL, subL], sr);
    expect(subProfile).not.toBeNull();
    expect(subProfile!.subBassPct).toBeGreaterThan(70);
    expect(subProfile!.sibilancePct).toBeLessThan(2);

    const brightProfile = analyzeSpectralProfileFromChannels([brightL, brightL], sr);
    expect(brightProfile).not.toBeNull();
    expect(brightProfile!.sibilancePct).toBeGreaterThan(40);
    expect(brightProfile!.brightnessHz).toBeGreaterThan(3000);

    expect(
      analyzeSpectralProfileFromChannels([new Float32Array(512), new Float32Array(512)], sr),
    ).toBeNull();
  });

  it('preserva envelope em buffer longo de 3 minutos (48 kHz) usando passo amostral', () => {
    const sr = 48000;
    const total = sr * 180;
    const left = new Float32Array(total);
    const right = new Float32Array(total);

    // Primeira metade: pulso suave (~0.25); segunda metade: picos largos (~0.9)
    left.fill(0.25, 0, total / 2);
    right.fill(0.25, 0, total / 2);
    for (let s = Math.floor(total * 0.55); s < Math.floor(total * 0.9); s += sr) {
      const pulseLen = Math.round(sr * 0.08);
      for (let j = 0; j < pulseLen && s + j < total; j++) {
        left[s + j] = 0.9;
        right[s + j] = 0.9;
      }
    }

    const peaks = extractWaveformPeaks(
      {
        sampleRate: sr,
        numberOfChannels: 2,
        length: total,
        getChannelData: (c) => (c === 0 ? left : right),
      },
      100,
    );

    expect(peaks).toHaveLength(100);
    expect(Math.max(...peaks)).toBe(1);
    expect(peaks[10]).toBeCloseTo(0.25 / 0.9, 2);
    expect(Math.max(...peaks.slice(55, 90))).toBe(1);
  });

  it('detecta BPM em faixa acustica/percussiva sem subgrave (banda media 180-3600 Hz, B2)', () => {
    const sr = 44100;
    const duration = 12;
    const length = sr * duration;
    const left = new Float32Array(length);
    const right = new Float32Array(length);

    // Som puramente medio-agudo (500 Hz + 1400 Hz), sem energia abaixo de 180 Hz, a 104 BPM
    const beatSamples = (60 / 104) * sr;
    const hitSamples = Math.round(0.06 * sr);
    for (let idx = 0; ; idx++) {
      const start = Math.round(idx * beatSamples);
      if (start >= length) break;
      for (let j = 0; j < hitSamples && start + j < length; j++) {
        const t = j / sr;
        const sample =
          0.5 * Math.sin(2 * Math.PI * 500 * t) * Math.exp(-t / 0.018) +
          0.35 * Math.sin(2 * Math.PI * 1400 * t) * Math.exp(-t / 0.012);
        left[start + j] = sample;
        right[start + j] = sample;
      }
    }

    const res = estimateBpmFromChannels([left, right], sr);
    expect(res.bpm).not.toBeNull();
    expect(Math.abs((res.bpm ?? 0) - 104)).toBeLessThanOrEqual(3);
  });

  it('mantem pulso rapido de 172 BPM sem cair pela metade e combina bumbo+caixa a 116 BPM (B2)', () => {
    const sr = 44100;
    const fast = estimateBpmFromChannels(createSyntheticBeatChannels(172, 12, sr), sr);
    expect(fast.bpm).not.toBeNull();
    expect(Math.abs((fast.bpm ?? 0) - 172)).toBeLessThanOrEqual(3);

    // Bumbo grave nos tempos 1 e 3 + caixa media (900 Hz) nos tempos 2 e 4 a 116 BPM
    const length = sr * 12;
    const left = new Float32Array(length);
    const right = new Float32Array(length);
    const beatSamples = (60 / 116) * sr;
    const hitSamples = Math.round(0.07 * sr);
    for (let beat = 0; ; beat++) {
      const start = Math.round(beat * beatSamples);
      if (start >= length) break;
      const isKick = beat % 2 === 0;
      for (let j = 0; j < hitSamples && start + j < length; j++) {
        const t = j / sr;
        const sample = isKick
          ? 0.8 * Math.sin(2 * Math.PI * 62 * t) * Math.exp(-t / 0.03)
          : 0.7 * Math.sin(2 * Math.PI * 900 * t) * Math.exp(-t / 0.015);
        left[start + j] = sample;
        right[start + j] = sample;
      }
    }
    const groove = estimateBpmFromChannels([left, right], sr);
    expect(groove.bpm).not.toBeNull();
    expect(Math.abs((groove.bpm ?? 0) - 116)).toBeLessThanOrEqual(3);
  });
});
