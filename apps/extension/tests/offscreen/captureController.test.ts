import { describe, expect, it, vi } from 'vitest';
import { getPresetById } from '@slowcore/audio-presets';
import {
  OffscreenCaptureController,
  type OffscreenAudioContextLike,
  type OffscreenAudioTrackLike,
  type OffscreenMediaStreamLike,
} from '../../src/offscreen/captureController.js';

function createMockTrack() {
  const listeners = new Set<() => void>();
  let stopped = false;

  const track: OffscreenAudioTrackLike & {
    emitEnded(): void;
    isStopped(): boolean;
    listenerCount(): number;
  } = {
    stop: vi.fn(() => {
      stopped = true;
    }),
    addEventListener: vi.fn((type: 'ended', listener: () => void) => {
      if (type === 'ended') {
        listeners.add(listener);
      }
    }),
    removeEventListener: vi.fn((type: 'ended', listener: () => void) => {
      if (type === 'ended') {
        listeners.delete(listener);
      }
    }),
    emitEnded() {
      for (const listener of Array.from(listeners)) {
        listener();
      }
    },
    isStopped() {
      return stopped;
    },
    listenerCount() {
      return listeners.size;
    },
  };

  return track;
}

function createMockStream(tracks: OffscreenAudioTrackLike[]): OffscreenMediaStreamLike {
  return {
    getAudioTracks: () => tracks,
    getTracks: () => tracks,
  };
}

function createMockOffscreenAudioContext(initialState: AudioContextState = 'running') {
  let state: AudioContextState = initialState;

  const createParam = (initial = 0) => {
    const p = {
      value: initial,
      setValueAtTime: vi.fn((val: number) => {
        p.value = val;
      }),
    };
    return p;
  };

  const makeNode = (extra: Record<string, unknown> = {}) => ({
    connect: vi.fn((target: unknown) => target),
    disconnect: vi.fn(),
    ...extra,
  });

  const sourceNode = makeNode();
  const resume = vi.fn(async () => {
    state = 'running';
  });
  const close = vi.fn(async () => {
    state = 'closed';
  });

  const context: OffscreenAudioContextLike = {
    sampleRate: 44100,
    currentTime: 0,
    get state() {
      return state;
    },
    destination: makeNode() as unknown as AudioDestinationNode,
    resume,
    close,
    createMediaStreamSource: vi.fn(
      () => sourceNode as unknown as MediaStreamAudioSourceNode,
    ),
    createGain: vi.fn(() => makeNode({ gain: createParam(1) })),
    createBiquadFilter: vi.fn(() =>
      makeNode({
        type: 'lowpass',
        frequency: createParam(350),
        Q: createParam(1),
        gain: createParam(0),
      }),
    ),
    createConvolver: vi.fn(() => makeNode({ buffer: null })),
    createWaveShaper: vi.fn(() => makeNode({ curve: null, oversample: 'none' })),
    createStereoPanner: vi.fn(() => makeNode({ pan: createParam(0) })),
    createOscillator: vi.fn(() =>
      makeNode({
        type: 'sine',
        frequency: createParam(0.1),
        start: vi.fn(),
        stop: vi.fn(),
      }),
    ),
    createDynamicsCompressor: vi.fn(() =>
      makeNode({
        threshold: createParam(-1.5),
        knee: createParam(3),
        ratio: createParam(18),
        attack: createParam(0.003),
        release: createParam(0.15),
      }),
    ),
    createBuffer: vi.fn((channels: number, length: number, sampleRate: number) => {
      const data = Array.from({ length: channels }, () => new Float32Array(length));
      return {
        sampleRate,
        length,
        numberOfChannels: channels,
        duration: length / sampleRate,
        getChannelData: (idx: number) => data[idx] ?? new Float32Array(length),
      } as unknown as AudioBuffer;
    }),
  } as unknown as OffscreenAudioContextLike;

  return { context, sourceNode, resume, close };
}

describe('OffscreenCaptureController', () => {
  it('inicia captura, retoma AudioContext suspenso, atualiza preset e encerra sem falsos ended', async () => {
    const track = createMockTrack();
    const stream = createMockStream([track]);
    const mockCtx = createMockOffscreenAudioContext('suspended');
    const onCaptureEnded = vi.fn();

    const controller = new OffscreenCaptureController({
      getTabAudioStream: vi.fn(async () => stream),
      createAudioContext: () => mockCtx.context,
      onCaptureEnded,
    });

    const slowed = getPresetById('slowed-reverb').settings;
    const started = await controller.startCapture(55, 'stream-55', slowed);

    expect(started.active).toBe(true);
    expect(started.tabId).toBe(55);
    expect(started.audioContextState).toBe('running');
    expect(started.settings.presetId).toBe('slowed-reverb');
    expect(mockCtx.resume).toHaveBeenCalledTimes(1);
    expect(mockCtx.context.createMediaStreamSource).toHaveBeenCalledWith(stream);
    expect(track.listenerCount()).toBe(1);

    const nightcore = getPresetById('nightcore').settings;
    const updated = controller.applySettings(nightcore);
    expect(updated.settings.presetId).toBe('nightcore');
    expect(updated.settings.speed).toBe(nightcore.speed);

    const stopped = await controller.stopCapture();
    expect(stopped.active).toBe(false);
    expect(stopped.tabId).toBeNull();
    expect(stopped.audioContextState).toBe('uninitialized');
    expect(track.isStopped()).toBe(true);
    expect(track.listenerCount()).toBe(0);
    expect(mockCtx.close).toHaveBeenCalledTimes(1);
    expect(onCaptureEnded).not.toHaveBeenCalled();
  });

  it('notifica onCaptureEnded quando o navegador ou usuario encerra o stream', async () => {
    const track = createMockTrack();
    const mockCtx = createMockOffscreenAudioContext('running');
    const onCaptureEnded = vi.fn();

    const controller = new OffscreenCaptureController({
      getTabAudioStream: vi.fn(async () => createMockStream([track])),
      createAudioContext: () => mockCtx.context,
      onCaptureEnded,
    });

    await controller.startCapture(77, 'stream-77', getPresetById('lofi').settings);
    track.emitEnded();

    await vi.waitFor(() => {
      expect(onCaptureEnded).toHaveBeenCalledWith(77);
    });
    expect(controller.getStatus().active).toBe(false);
    expect(track.isStopped()).toBe(true);
  });

  it('encerra sessao anterior ao iniciar em outra aba e falha se stream vier sem faixa de audio', async () => {
    const track1 = createMockTrack();
    const track2 = createMockTrack();
    const ctx1 = createMockOffscreenAudioContext('running');
    const ctx2 = createMockOffscreenAudioContext('running');
    const onCaptureEnded = vi.fn();

    let callCount = 0;
    const controller = new OffscreenCaptureController({
      getTabAudioStream: vi.fn(async (streamId: string) => {
        callCount += 1;
        if (streamId === 'empty-stream') {
          return createMockStream([]);
        }
        return createMockStream([callCount === 1 ? track1 : track2]);
      }),
      createAudioContext: () => (callCount === 1 ? ctx1.context : ctx2.context),
      onCaptureEnded,
    });

    await controller.startCapture(10, 's1', getPresetById('slowed-reverb').settings);
    const second = await controller.startCapture(
      20,
      's2',
      getPresetById('sped-up').settings,
    );

    expect(track1.isStopped()).toBe(true);
    expect(ctx1.close).toHaveBeenCalledTimes(1);
    expect(onCaptureEnded).not.toHaveBeenCalled();
    expect(second.tabId).toBe(20);
    expect(second.settings.presetId).toBe('sped-up');

    await expect(
      controller.startCapture(30, 'empty-stream', getPresetById('slowed-reverb').settings),
    ).rejects.toThrow(/faixa de áudio/i);
    expect(controller.getStatus().active).toBe(false);
  });
});
