import { describe, expect, it, vi } from 'vitest';
import { getPresetById } from '@slowcore/audio-presets';
import {
  calculateRenderedFrameCount,
  renderAudioOffline,
} from '../../src/audio/offlineRenderer.js';
import { TARGET_PEAK_LINEAR } from '../../src/audio/wavEncoder.js';

function createMockParam(initial = 0) {
  const param = {
    value: initial,
    setValueAtTime: vi.fn((val: number) => {
      param.value = val;
    }),
  };
  return param;
}

function createMockNode() {
  return {
    connect: vi.fn((target: unknown) => target),
    disconnect: vi.fn(),
  };
}

describe('calculateRenderedFrameCount', () => {
  it('mantem duracao exata em bypass sem cauda de reverb', () => {
    const sampleRate = 44100;
    const inputLength = sampleRate * 10;
    const estimate = calculateRenderedFrameCount(
      inputLength,
      sampleRate,
      getPresetById('normal').settings,
    );

    expect(estimate.effectiveSpeed).toBe(1);
    expect(estimate.tailSeconds).toBe(0);
    expect(estimate.durationSeconds).toBe(10);
    expect(estimate.frameCount).toBe(sampleRate * 10);
  });

  it('aumenta duracao proporcionalmente no slowed-reverb e soma cauda da sala hall', () => {
    const sampleRate = 44100;
    const inputLength = sampleRate * 10;
    const estimate = calculateRenderedFrameCount(
      inputLength,
      sampleRate,
      getPresetById('slowed-reverb').settings,
    );

    expect(estimate.effectiveSpeed).toBe(0.85);
    expect(estimate.tailSeconds).toBe(2.4);
    const expectedSeconds = 10 / 0.85 + 2.4;
    expect(estimate.durationSeconds).toBeCloseTo(expectedSeconds, 5);
    expect(estimate.frameCount).toBe(Math.ceil(expectedSeconds * sampleRate));
  });

  it('encurta corpo no nightcore e soma cauda da sala room', () => {
    const sampleRate = 48000;
    const inputLength = sampleRate * 10;
    const estimate = calculateRenderedFrameCount(
      inputLength,
      sampleRate,
      getPresetById('nightcore').settings,
    );

    expect(estimate.effectiveSpeed).toBe(1.28);
    expect(estimate.tailSeconds).toBe(1.1);
    const expectedSeconds = 10 / 1.28 + 1.1;
    expect(estimate.durationSeconds).toBeCloseTo(expectedSeconds, 5);
    expect(estimate.frameCount).toBe(Math.ceil(expectedSeconds * sampleRate));
  });
});

describe('renderAudioOffline', () => {
  it('configura source, renderiza grafo e devolve WAV normalizado com cabecalho valido', async () => {
    const sampleRate = 44100;
    const inputLen = 4410;
    const inL = new Float32Array(inputLen).fill(0.5);
    const inR = new Float32Array(inputLen).fill(-0.5);
    const inputBuffer = {
      sampleRate,
      numberOfChannels: 2,
      length: inputLen,
      duration: inputLen / sampleRate,
      getChannelData: (ch: number) => (ch === 0 ? inL : inR),
    } as unknown as AudioBuffer;

    const sourceMock = {
      ...createMockNode(),
      buffer: null as AudioBuffer | null,
      playbackRate: createMockParam(1),
      detune: createMockParam(0),
      start: vi.fn(),
    };

    const capturedContextParams: Array<{ channels: number; length: number; sr: number }> = [];
    let renderedOut: AudioBuffer | null = null;

    const createOfflineContext = (
      numberOfChannels: number,
      length: number,
      sr: number,
    ): OfflineAudioContext => {
      capturedContextParams.push({ channels: numberOfChannels, length, sr });

      const outL = new Float32Array(length);
      const outR = new Float32Array(length);
      for (let i = 0; i < length; i++) {
        outL[i] = Math.sin((2 * Math.PI * 440 * i) / sr) * 1.4;
        outR[i] = Math.cos((2 * Math.PI * 440 * i) / sr) * 1.4;
      }

      renderedOut = {
        sampleRate: sr,
        numberOfChannels,
        length,
        duration: length / sr,
        getChannelData: (ch: number) => (ch === 0 ? outL : outR),
      } as unknown as AudioBuffer;

      return {
        sampleRate: sr,
        currentTime: 0,
        destination: createMockNode() as unknown as AudioDestinationNode,
        createBufferSource: () => sourceMock as unknown as AudioBufferSourceNode,
        createGain: () => ({ ...createMockNode(), gain: createParam(1) }) as unknown as GainNode,
        createBiquadFilter: () =>
          ({
            ...createMockNode(),
            type: 'lowpass',
            frequency: createParam(350),
            Q: createParam(1),
            gain: createParam(0),
          }) as unknown as BiquadFilterNode,
        createConvolver: () =>
          ({ ...createMockNode(), buffer: null }) as unknown as ConvolverNode,
        createWaveShaper: () =>
          ({ ...createMockNode(), curve: null, oversample: 'none' }) as unknown as WaveShaperNode,
        createStereoPanner: () =>
          ({ ...createMockNode(), pan: createParam(0) }) as unknown as StereoPannerNode,
        createOscillator: () =>
          ({
            ...createMockNode(),
            type: 'sine',
            frequency: createParam(0.14),
            start: vi.fn(),
            stop: vi.fn(),
          }) as unknown as OscillatorNode,
        createDynamicsCompressor: () =>
          ({
            ...createMockNode(),
            threshold: createParam(-1.5),
            knee: createParam(3),
            ratio: createParam(18),
            attack: createParam(0.003),
            release: createParam(0.15),
          }) as unknown as DynamicsCompressorNode,
        createBuffer: (ch: number, len: number, bufSr: number) => {
          const data = Array.from({ length: ch }, () => new Float32Array(len));
          return {
            numberOfChannels: ch,
            length: len,
            sampleRate: bufSr,
            duration: len / bufSr,
            getChannelData: (c: number) => data[c]!,
          } as unknown as AudioBuffer;
        },
        startRendering: vi.fn(async () => renderedOut!),
      } as unknown as OfflineAudioContext;
    };

    const settings = {
      ...getPresetById('slowed-reverb').settings,
      pitchSemitones: -2,
    };

    const result = await renderAudioOffline(inputBuffer, settings, {
      createOfflineContext,
    });

    expect(capturedContextParams).toHaveLength(1);
    expect(capturedContextParams[0]!.channels).toBe(2);
    expect(sourceMock.buffer).toBe(inputBuffer);
    expect(sourceMock.playbackRate.value).toBe(0.85);
    expect(sourceMock.detune.value).toBe(-200);
    expect(sourceMock.start).toHaveBeenCalledWith(0);

    expect(result.peakBeforeNormalization).toBeGreaterThan(1.3);
    expect(result.peakAfterNormalization).toBeCloseTo(TARGET_PEAK_LINEAR, 5);

    const view = new DataView(result.wavBuffer);
    const riff = String.fromCharCode(
      view.getUint8(0),
      view.getUint8(1),
      view.getUint8(2),
      view.getUint8(3),
    );
    const wave = String.fromCharCode(
      view.getUint8(8),
      view.getUint8(9),
      view.getUint8(10),
      view.getUint8(11),
    );
    expect(riff).toBe('RIFF');
    expect(wave).toBe('WAVE');
  });
});

function createParam(initial = 0) {
  return createMockParam(initial);
}
