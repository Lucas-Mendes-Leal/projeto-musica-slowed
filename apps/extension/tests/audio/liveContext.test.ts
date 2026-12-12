import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  ANDROID_LATENCY_SECONDS,
  createLiveAudioContext,
  getLiveAudioContextOptions,
} from '../../src/audio/liveContext.js';

const ANDROID_UA =
  'Mozilla/5.0 (Linux; Android 15; moto g05; wv) AppleWebKit/537.36 Chrome/158.0.0.0 Mobile Safari/537.36';
const WINDOWS_UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/158.0.0.0 Safari/537.36';

describe('liveContext', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('pede uma fila de som maior no Android, para não chiar', () => {
    expect(getLiveAudioContextOptions(ANDROID_UA)).toEqual({
      latencyHint: ANDROID_LATENCY_SECONDS,
    });
  });

  it('mantém o padrão do navegador no PC', () => {
    expect(getLiveAudioContextOptions(WINDOWS_UA)).toEqual({});
    expect(getLiveAudioContextOptions('')).toEqual({});
  });

  it('cria o AudioContext com a fila do aparelho', () => {
    const AudioContextMock = vi.fn();
    vi.stubGlobal('AudioContext', AudioContextMock);
    vi.stubGlobal('navigator', { userAgent: ANDROID_UA });
    createLiveAudioContext();
    expect(AudioContextMock).toHaveBeenCalledWith({ latencyHint: ANDROID_LATENCY_SECONDS });
  });
});
