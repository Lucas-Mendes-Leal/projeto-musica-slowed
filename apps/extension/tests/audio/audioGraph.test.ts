import { describe, expect, it, vi } from 'vitest';
import { getPresetById } from '@slowcore/audio-presets';
import {
  AudioGraphController,
  EQ_FREQUENCIES,
  LIMITER_CONFIG,
  PAN_8D_DEPTH,
  computeGraphParameters,
  computeLowPassQ,
  createSaturationCurve,
} from '../../src/audio/audioGraph.js';

interface MockParam {
  value: number;
  setValueAtTime: ReturnType<typeof vi.fn>;
}

interface MockNode {
  kind: string;
  connections: unknown[];
  connect: ReturnType<typeof vi.fn>;
  disconnect: ReturnType<typeof vi.fn>;
  gain?: MockParam;
  frequency?: MockParam;
  Q?: MockParam;
  type?: string;
  buffer?: AudioBuffer | null;
  curve?: Float32Array | null;
  oversample?: OverSampleType;
  pan?: MockParam;
  threshold?: MockParam;
  knee?: MockParam;
  ratio?: MockParam;
  attack?: MockParam;
  release?: MockParam;
  start?: ReturnType<typeof vi.fn>;
  stop?: ReturnType<typeof vi.fn>;
}

function createParam(initial = 0): MockParam {
  const param: MockParam = {
    value: initial,
    setValueAtTime: vi.fn((val: number) => {
      param.value = val;
    }),
  };
  return param;
}

function createMockNode(kind: string, extra: Record<string, unknown> = {}): MockNode {
  const node: MockNode = {
    kind,
    connections: [],
    connect: vi.fn((target: unknown) => {
      node.connections.push(target);
      return target;
    }),
    disconnect: vi.fn(() => {
      node.connections = [];
    }),
    ...extra,
  };
  return node;
}

function createMockAudioContext() {
  const createdNodes: MockNode[] = [];
  const createBufferCalls: Array<{ channels: number; length: number; sampleRate: number }> = [];

  const destination = createMockNode('destination');
  const sourceNode = createMockNode('source');

  const context = {
    sampleRate: 44100,
    currentTime: 1.25,
    destination: destination as unknown as AudioDestinationNode,
    createGain: vi.fn(() => {
      const node = createMockNode('gain', { gain: createParam(1) });
      createdNodes.push(node);
      return node as unknown as GainNode;
    }),
    createBiquadFilter: vi.fn(() => {
      const node = createMockNode('biquad', {
        type: 'lowpass',
        frequency: createParam(350),
        Q: createParam(1),
        gain: createParam(0),
      });
      createdNodes.push(node);
      return node as unknown as BiquadFilterNode;
    }),
    createConvolver: vi.fn(() => {
      const node = createMockNode('convolver', { buffer: null });
      createdNodes.push(node);
      return node as unknown as ConvolverNode;
    }),
    createWaveShaper: vi.fn(() => {
      const node = createMockNode('waveShaper', { curve: null, oversample: 'none' });
      createdNodes.push(node);
      return node as unknown as WaveShaperNode;
    }),
    createStereoPanner: vi.fn(() => {
      const node = createMockNode('stereoPanner', { pan: createParam(0) });
      createdNodes.push(node);
      return node as unknown as StereoPannerNode;
    }),
    createOscillator: vi.fn(() => {
      const node = createMockNode('oscillator', {
        type: 'sine',
        frequency: createParam(440),
        start: vi.fn(),
        stop: vi.fn(),
      });
      createdNodes.push(node);
      return node as unknown as OscillatorNode;
    }),
    createDynamicsCompressor: vi.fn(() => {
      const node = createMockNode('compressor', {
        threshold: createParam(-24),
        knee: createParam(30),
        ratio: createParam(12),
        attack: createParam(0.003),
        release: createParam(0.25),
      });
      createdNodes.push(node);
      return node as unknown as DynamicsCompressorNode;
    }),
    createBuffer: vi.fn((channels: number, length: number, sampleRate: number) => {
      createBufferCalls.push({ channels, length, sampleRate });
      const data = Array.from({ length: channels }, () => new Float32Array(length));
      return {
        numberOfChannels: channels,
        length,
        sampleRate,
        duration: length / sampleRate,
        getChannelData: (ch: number) => data[ch]!,
      } as unknown as AudioBuffer;
    }),
  };

  return {
    context: context as unknown as BaseAudioContext,
    rawContext: context,
    sourceNode,
    destination,
    createdNodes,
    createBufferCalls,
  };
}

describe('computeGraphParameters', () => {
  it('ativa bypass limpo em normal ou quando enabled e false', () => {
    const disabled = computeGraphParameters({
      presetId: 'slowed-reverb',
      enabled: false,
      speed: 0.85,
      reverbRoom: 'hall',
      reverbWet: 0.4,
    });

    expect(disabled.isBypassed).toBe(true);
    expect(disabled.bypassGain).toBe(1);
    expect(disabled.activeGain).toBe(0);
    expect(disabled.playbackRate).toBe(1);
    expect(disabled.preservePitch).toBe(true);
    expect(disabled.detuneCents).toBe(0);
    expect(disabled.pan8dDepth).toBe(0);
    expect(disabled.reverbActive).toBe(false);

    const normal = computeGraphParameters(getPresetById('normal').settings);
    expect(normal.isBypassed).toBe(true);
    expect(normal.bypassGain).toBe(1);
  });

  it('calcula equal-power dry/wet, pitch acoplado e 8D corretamente', () => {
    const slowed = computeGraphParameters(getPresetById('slowed-reverb').settings);
    expect(slowed.isBypassed).toBe(false);
    expect(slowed.activeGain).toBe(1);
    expect(slowed.bypassGain).toBe(0);
    expect(slowed.reverbActive).toBe(true);
    expect(slowed.dryGain ** 2 + slowed.wetGain ** 2).toBeCloseTo(1, 5);
    expect(slowed.playbackRate).toBe(0.85);
    expect(slowed.preservePitch).toBe(false);

    const audio8d = computeGraphParameters(getPresetById('8d-audio').settings);
    expect(audio8d.pan8dDepth).toBe(PAN_8D_DEPTH);
    expect(audio8d.settings.reverbRoom).toBe('dream');

    const customPitch = computeGraphParameters({
      presetId: 'custom',
      enabled: true,
      pitchSemitones: 3,
    });
    expect(customPitch.detuneCents).toBe(300);

    expect(computeLowPassQ(14000)).toBe(EQ_FREQUENCIES.lowPassQ);
    expect(computeLowPassQ(520)).toBeGreaterThan(2.0);
    expect(computeLowPassQ(400)).toBe(2.6);

    expect(createSaturationCurve(0)).toBeNull();
    const curve = createSaturationCurve(0.45);
    expect(curve).toBeInstanceOf(Float32Array);
    expect(curve![0]).toBeCloseTo(-1, 5);
    expect(curve![curve!.length - 1]).toBeCloseTo(1, 5);
  });
});

describe('AudioGraphController', () => {
  it('monta os nos, configura limiter e faz cache de Impulse Response', () => {
    const mock = createMockAudioContext();
    const slowedSettings = getPresetById('slowed-reverb').settings;

    const controller = new AudioGraphController(
      mock.context,
      mock.sourceNode as unknown as AudioNode,
      mock.destination as unknown as AudioNode,
      slowedSettings,
    );

    expect(mock.sourceNode.connections).toHaveLength(2);
    expect(mock.createBufferCalls).toHaveLength(1);

    const compressor = mock.createdNodes.find((n) => n.kind === 'compressor')!;
    expect(compressor.threshold?.value).toBe(LIMITER_CONFIG.threshold);
    expect(compressor.ratio?.value).toBe(LIMITER_CONFIG.ratio);
    expect(compressor.connections).toContain(mock.destination);

    const oscillator = mock.createdNodes.find((n) => n.kind === 'oscillator')!;
    expect(oscillator.start).toHaveBeenCalledWith(0);

    // Reaplicar slowed-reverb com mesma sala reutiliza IR em cache
    controller.applySettings({ ...slowedSettings, reverbWet: 0.45 });
    expect(mock.createBufferCalls).toHaveLength(1);

    // Trocar para outra sala gera nova IR apenas uma vez
    controller.applySettings({ ...slowedSettings, reverbRoom: 'cathedral' });
    expect(mock.createBufferCalls).toHaveLength(2);

    // Voltar para hall usa cache existente
    controller.applySettings(slowedSettings);
    expect(mock.createBufferCalls).toHaveLength(2);

    controller.dispose();
  });

  it('alterna para bypass e volta para ativo sem quebrar o grafo e suporta dispose idempotente', () => {
    const mock = createMockAudioContext();
    const controller = new AudioGraphController(
      mock.context,
      mock.sourceNode as unknown as AudioNode,
      undefined,
      getPresetById('8d-audio').settings,
    );

    const paramsBypass = controller.applySettings({
      ...getPresetById('8d-audio').settings,
      enabled: false,
    });
    expect(paramsBypass.isBypassed).toBe(true);
    expect(controller.getParameters().bypassGain).toBe(1);
    expect(controller.getParameters().activeGain).toBe(0);

    const paramsActive = controller.applySettings(getPresetById('nightcore').settings);
    expect(paramsActive.isBypassed).toBe(false);
    expect(controller.getSettings().presetId).toBe('nightcore');

    controller.dispose();
    controller.dispose();

    const oscillator = mock.createdNodes.find((n) => n.kind === 'oscillator')!;
    expect(oscillator.stop).toHaveBeenCalledTimes(1);

    // Chamadas apos dispose nao devem gerar erro nem recriar IR
    const callsBefore = mock.createBufferCalls.length;
    controller.applySettings(getPresetById('ultra-slowed').settings);
    expect(mock.createBufferCalls.length).toBe(callsBefore);
  });

  it('aplica highPassHz, lowPassQ ressonante e curva de saturacao nos nos', () => {
    const mock = createMockAudioContext();
    const controller = new AudioGraphController(
      mock.context,
      mock.sourceNode as unknown as AudioNode,
      mock.destination as unknown as AudioNode,
      getPresetById('lofi').settings,
    );

    const waveShaper = mock.createdNodes.find((n) => n.kind === 'waveShaper')!;
    expect(waveShaper.curve).toBeInstanceOf(Float32Array);

    const biquads = mock.createdNodes.filter((n) => n.kind === 'biquad');
    const highPass = biquads.find((n) => n.type === 'highpass')!;
    const reverbHighPasses = biquads.filter(
      (n) =>
        n.type === 'highpass' &&
        n.frequency?.value === EQ_FREQUENCIES.reverbHighPassHz,
    );
    const wetGain = mock.createdNodes.find(
      (n) => n.kind === 'gain' && n.connections.some((c) => reverbHighPasses.includes(c as typeof n)),
    );
    const convolver = mock.createdNodes.find((n) => n.kind === 'convolver')!;
    const lowPass = biquads.find((n) => n.type === 'lowpass')!;
    expect(highPass.frequency?.value).toBe(120);
    expect(reverbHighPasses).toHaveLength(2);
    expect(wetGain).toBeDefined();
    expect(reverbHighPasses[0]?.connections).toContain(reverbHighPasses[1]);
    expect(reverbHighPasses[1]?.connections).toContain(convolver);
    expect(lowPass.Q?.value).toBe(EQ_FREQUENCIES.lowPassQ);

    controller.applySettings(getPresetById('underwater').settings);
    expect(waveShaper.curve).toBeNull();
    expect(lowPass.Q?.value).toBeGreaterThan(2.0);

    controller.dispose();
  });
});
