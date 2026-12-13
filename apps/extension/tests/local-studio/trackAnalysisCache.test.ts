// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { SpectralProfile } from '@slowcore/audio-presets';
import {
  MAX_CACHED_TRACK_ANALYSES,
  buildTrackAnalysisKey,
  clearTrackAnalysisCache,
  readTrackAnalysis,
  resolveTrackAnalysis,
  writeTrackAnalysis,
} from '../../src/local-studio/trackAnalysisCache.js';

function createFakeBuffer(durationSeconds = 180): AudioBuffer {
  const sampleRate = 44100;
  const ch0 = new Float32Array(512).fill(0.25);
  const ch1 = new Float32Array(512).fill(-0.25);
  return {
    sampleRate,
    numberOfChannels: 2,
    length: sampleRate * durationSeconds,
    duration: durationSeconds,
    getChannelData: (ch: number) => (ch === 0 ? ch0 : ch1),
  } as unknown as AudioBuffer;
}

describe('trackAnalysisCache (Etapa 14.1)', () => {
  beforeEach(() => {
    clearTrackAnalysisCache();
  });

  it('gera chave por trackId ou arquivo >= 1 KB e reaproveita BPM/espectro/forma de onda/volume no cache hit', () => {
    const smallTestFile = new File(['a'], 'tiny.wav', { type: 'audio/wav' });
    expect(buildTrackAnalysisKey(smallTestFile)).toBeNull();

    const realSizedFile = new File([new Uint8Array(2048)], 'faixa-real.m4a', {
      type: 'audio/mp4',
      lastModified: 1_700_000_000_000,
    });
    const key = buildTrackAnalysisKey(realSizedFile);
    expect(key).toBe('file:faixa-real.m4a:2048:1700000000000');

    const playlistKey = buildTrackAnalysisKey({
      id: 'q-1',
      trackId: 'yt-123',
      file: new File([], 'yt.opus'),
    });
    expect(playlistKey).toBe('track:yt-123');

    const spectral: SpectralProfile = {
      subBassPct: 18,
      muddinessPct: 14,
      sibilancePct: 8,
      brightnessHz: 2400,
    };
    const estimateBpm = vi.fn(() => ({ bpm: 128, confidence: 0.9 }));
    const analyzeSpectral = vi.fn(() => spectral);
    const extractWaveform = vi.fn(() => new Array(100).fill(0.5));
    const adapter = { estimateBpm, analyzeSpectral, extractWaveform };

    const buffer = createFakeBuffer(190);
    const first = resolveTrackAnalysis(playlistKey, buffer, adapter, 100);
    expect(first.bpm).toBe(128);
    expect(first.spectral).toEqual(spectral);
    expect(first.waveformPeaks).toHaveLength(100);
    expect(typeof first.loudnessLufs).toBe('number');
    expect(estimateBpm).toHaveBeenCalledTimes(1);
    expect(analyzeSpectral).toHaveBeenCalledTimes(1);
    expect(extractWaveform).toHaveBeenCalledTimes(1);

    // Segunda chamada não recalcula
    const second = resolveTrackAnalysis(playlistKey, buffer, adapter, 100);
    expect(second).toEqual(first);
    expect(estimateBpm).toHaveBeenCalledTimes(1);
    expect(extractWaveform).toHaveBeenCalledTimes(1);

    // Se a duração mudar significativamente, invalida e recalcula
    resolveTrackAnalysis(playlistKey, createFakeBuffer(220), adapter, 100);
    expect(estimateBpm).toHaveBeenCalledTimes(2);
  });

  it('limita o cache em MAX_CACHED_TRACK_ANALYSES mantendo as entradas mais recentes', () => {
    for (let i = 0; i < MAX_CACHED_TRACK_ANALYSES + 10; i++) {
      writeTrackAnalysis(`track:k-${i}`, {
        bpm: 120,
        spectral: null,
        waveformPeaks: [0.5],
        loudnessLufs: -14,
        durationSeconds: 180,
        updatedAtMs: 1_000 + i,
      });
    }

    expect(readTrackAnalysis('track:k-0')).toBeNull();
    expect(readTrackAnalysis(`track:k-${MAX_CACHED_TRACK_ANALYSES + 9}`)).not.toBeNull();
  });
});
