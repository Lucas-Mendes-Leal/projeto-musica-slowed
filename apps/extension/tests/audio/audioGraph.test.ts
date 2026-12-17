import { describe, expect, it, vi } from 'vitest';
import { getPresetById } from '@slowcore/audio-presets';
import {
  AudioGraphController,
  EQ_FREQUENCIES,
  LIMITER_CONFIG,
  LIVE_PARAM_SMOOTH_TIME_CONSTANT,
  PAN_8D_DEPTH,
  computeGraphParameters,
  computeLowPassQ,
  createSaturationCurve,
} from '../../src/audio/audioGraph.js';
import { TEXTURE_CONFIG, generateHissSamples } from '../../src/audio/textureNoise.js';
import { PEAK_GUARD_CONFIG, compressorMakeupDb, createPeakGuardCurve } from '../../src/audio/peakGuard.js';
import {
  RAIN_LEVEL_CONFIG,
  computeRainGain,
  setRainTextureUrlResolver,
} from '../../src/audio/rainTextures.js';
import { combinePresets } from '@slowcore/audio-presets';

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
  delayTime?: MockParam;
  loop?: boolean;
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
    createDelay: vi.fn(() => {
      const node = createMockNode('delay', { delayTime: createParam(0) });
      createdNodes.push(node);
      return node as unknown as DelayNode;
    }),
    createBufferSource: vi.fn(() => {
      const node = createMockNode('bufferSource', {
        buffer: null,
        loop: false,
        start: vi.fn(),
        stop: vi.fn(),
      });
      createdNodes.push(node);
      return node as unknown as AudioBufferSourceNode;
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
    // Pendência 18.P1: compressor → ganho (desfaz o automático do compressor e divide por 4) → trava de pico (curva fixa) → saída
    const guardGain = compressor.connections[0] as unknown as MockNode;
    expect(guardGain.kind).toBe('gain');
    expect(guardGain.gain?.value).toBeCloseTo(Math.pow(10, -compressorMakeupDb() / 20) / PEAK_GUARD_CONFIG.inputRange, 12);
    const guardShaper = guardGain.connections[0] as unknown as MockNode;
    expect(guardShaper.kind).toBe('waveShaper');
    expect(guardShaper.curve).toBe(createPeakGuardCurve());
    expect(guardShaper.oversample).toBe('none');
    expect(guardShaper.connections).toContain(mock.destination);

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

describe('texturas Fita Cassete, Chuva e Tempestade (Etapa 6.4)', () => {
  const peakOf = (channels: readonly Float32Array[]) =>
    Math.max(...channels.map((c) => c.reduce((m, v) => Math.max(m, Math.abs(v)), 0)));

  it('chiado gerado tem nivel maximo conhecido, e sempre o mesmo e nunca estoura', () => {
    const hiss = generateHissSamples(44100);
    expect(peakOf(hiss)).toBeLessThanOrEqual(0.43);
    expect(0.43 * TEXTURE_CONFIG.tapeHissMaxGain).toBeLessThan(0.01);
    expect(generateHissSamples(1000)[0]).toEqual(generateHissSamples(1000)[0]);
    for (const data of hiss) {
      expect(data.every((v) => Number.isFinite(v))).toBe(true);
    }
  });

  it('parametros: textura so com efeito ligado', () => {
    const cassette = computeGraphParameters(getPresetById('cassette').settings);
    expect(cassette.wowFlutter).toBe(0.5);
    expect(cassette.tapeHissGain).toBeCloseTo(0.45 * TEXTURE_CONFIG.tapeHissMaxGain, 6);
    expect(cassette.rainLevel).toBe(0);

    expect(computeGraphParameters(getPresetById('rain').settings).rainLevel).toBe(0.5);
    expect(computeGraphParameters(getPresetById('storm').settings).stormLevel).toBe(0.5);
    const rainOff = computeGraphParameters({ ...getPresetById('rain').settings, enabled: false });
    expect(rainOff.rainLevel).toBe(0);
    expect(computeGraphParameters(getPresetById('nightcore').settings).wowFlutter).toBe(0);
  });

  it('fita cria atraso e chiado so quando preciso, silencia na pausa e limpa no dispose', () => {
    const mock = createMockAudioContext();
    const controller = new AudioGraphController(
      mock.context,
      mock.sourceNode as unknown as AudioNode,
      mock.destination as unknown as AudioNode,
      getPresetById('nightcore').settings,
    );
    expect(mock.rawContext.createDelay).not.toHaveBeenCalled();
    expect(mock.rawContext.createBufferSource).not.toHaveBeenCalled();

    controller.applySettings(combinePresets('slowed-reverb', 'cassette'));
    expect(mock.rawContext.createDelay).toHaveBeenCalledTimes(1);
    const sources = mock.createdNodes.filter((n) => n.kind === 'bufferSource');
    expect(sources).toHaveLength(1);
    expect(sources[0]!.loop).toBe(true);

    const limiter = mock.createdNodes.find((n) => n.kind === 'compressor')!;
    const hissGain = mock.createdNodes.find(
      (n) => n.kind === 'gain' && n.connections.includes(limiter),
    )!;
    const hissLevel = 0.45 * TEXTURE_CONFIG.tapeHissMaxGain;
    expect(hissGain.gain!.value).toBeCloseTo(hissLevel, 6);

    controller.setSourcePlaying(false);
    expect(hissGain.gain!.value).toBe(0);
    controller.setSourcePlaying(true);
    expect(hissGain.gain!.value).toBeCloseTo(hissLevel, 6);

    controller.applySettings({ ...getPresetById('cassette').settings, enabled: false });
    expect(hissGain.gain!.value).toBe(0);
    expect(mock.rawContext.createDelay).toHaveBeenCalledTimes(1);

    controller.dispose();
    expect(sources[0]!.stop!.mock.calls.length).toBe(1);
  });

  it('chuva gravada: carrega o loop, toca no volume certo, silencia na pausa e limpa', async () => {
    const decoded = { duration: 43, length: 43, numberOfChannels: 2 } as unknown as AudioBuffer;
    const fetchMock = vi.fn(async () => ({ ok: true, arrayBuffer: async () => new ArrayBuffer(8) }));
    vi.stubGlobal('fetch', fetchMock);
    setRainTextureUrlResolver((path) => `ext://${path}`);
    try {
      const mock = createMockAudioContext();
      Object.assign(mock.rawContext, { decodeAudioData: vi.fn(async () => decoded) });
      const controller = new AudioGraphController(
        mock.context,
        mock.sourceNode as unknown as AudioNode,
        mock.destination as unknown as AudioNode,
        combinePresets('slowed-reverb', 'rain'),
      );
      // chuva nao usa a fita
      expect(mock.rawContext.createDelay).not.toHaveBeenCalled();
      await vi.waitFor(() => expect(mock.rawContext.createBufferSource).toHaveBeenCalledTimes(1));
      expect(fetchMock).toHaveBeenCalledWith('ext://textures/rain-calm.ogg');

      const source = mock.createdNodes.find((n) => n.kind === 'bufferSource')!;
      expect(source.buffer).toBe(decoded);
      expect(source.loop).toBe(true);
      expect(source.start).toHaveBeenCalledTimes(1);

      const limiter = mock.createdNodes.find((n) => n.kind === 'compressor')!;
      const rainGain = mock.createdNodes.find(
        (n) => n.kind === 'gain' && n.connections.includes(limiter),
      )!;
      expect(source.connections).toContain(rainGain);
      expect(rainGain.gain!.value).toBeCloseTo(computeRainGain('rain', 0.5, -16), 6);

      // a exportacao informa o volume da musica: musica mais alta, chuva mais alta junto
      controller.setMusicLoudness(-10);
      expect(rainGain.gain!.value).toBeCloseTo(computeRainGain('rain', 0.5, -10), 6);

      controller.setSourcePlaying(false);
      expect(rainGain.gain!.value).toBe(0);
      controller.setSourcePlaying(true);

      // trocar para um preset sem chuva zera a camada (nao fica grudada)
      controller.applySettings(getPresetById('nightcore').settings);
      expect(rainGain.gain!.value).toBe(0);

      controller.dispose();
      expect(source.stop).toHaveBeenCalledTimes(1);
    } finally {
      setRainTextureUrlResolver(null);
      vi.unstubAllGlobals();
    }
  });

  it('ao vivo, mede a musica e a chuva acompanha o volume dela', async () => {
    vi.useFakeTimers();
    setRainTextureUrlResolver(() => null);
    try {
      const mock = createMockAudioContext();
      let level = 0.1;
      Object.assign(mock.rawContext, {
        createAnalyser: vi.fn(() => {
          const node = createMockNode('analyser', {
            fftSize: 2048,
            getFloatTimeDomainData: (out: Float32Array) => out.fill(level),
          });
          mock.createdNodes.push(node);
          return node as unknown as AnalyserNode;
        }),
      });
      const controller = new AudioGraphController(
        mock.context,
        mock.sourceNode as unknown as AudioNode,
        mock.destination as unknown as AudioNode,
        getPresetById('storm').settings,
      );
      const limiter = mock.createdNodes.find((n) => n.kind === 'compressor')!;
      const stormGain = mock.createdNodes.find(
        (n) => n.kind === 'gain' && n.connections.includes(limiter),
      )!;
      const lufsOf = (amp: number) => -0.691 + 10 * Math.log10(2 * amp * amp);
      const gainDbAt = (lufs: number) => 20 * Math.log10(computeRainGain('storm', 0.5, lufs));
      const currentDb = () => 20 * Math.log10(stormGain.gain!.value);

      // antes da primeira medida a chuva espera em silencio (nada de chutar o volume)
      expect(stormGain.gain!.value).toBe(0);
      // musica calma: a primeira medida ja vale, sem partir de um volume alto
      level = 0.02;
      vi.advanceTimersByTime(RAIN_LEVEL_CONFIG.meterIntervalMs);
      expect(currentDb()).toBeCloseTo(gainDbAt(lufsOf(0.02)), 3);

      // a musica estoura (+14 dB): a chuva sobe com calma, sem pular na hora
      level = 0.1;
      vi.advanceTimersByTime(1000);
      const afterOneSecond = currentDb() - gainDbAt(lufsOf(0.02));
      expect(afterOneSecond).toBeGreaterThan(3);
      expect(afterOneSecond).toBeLessThan(9);
      vi.advanceTimersByTime(15_000);
      expect(currentDb()).toBeCloseTo(gainDbAt(lufsOf(0.1)), 1);

      // a musica acalma de novo (-14 dB): em 4 s a chuva ja desceu junto
      level = 0.02;
      vi.advanceTimersByTime(4000);
      expect(Math.abs(currentDb() - gainDbAt(lufsOf(0.02)))).toBeLessThan(0.1);

      // usuario baixa o volume do player pela metade: a chuva cai na hora (-6 dB)...
      const beforeVolume = stormGain.gain!.value;
      controller.setSourceVolume(0.5);
      expect(stormGain.gain!.value).toBeCloseTo(beforeVolume * 0.5, 6);
      // ...e o medidor nao confunde isso com a musica acalmando
      level = 0.01;
      vi.advanceTimersByTime(5000);
      expect(Math.abs(20 * Math.log10(stormGain.gain!.value / (beforeVolume * 0.5)))).toBeLessThan(0.2);
      controller.setSourceVolume(0);
      expect(stormGain.gain!.value).toBe(0);
      controller.setSourceVolume(1);
      level = 0.02;

      // silencio (pausa ou fim) nao derruba a medida
      const before = stormGain.gain!.value;
      level = 0;
      vi.advanceTimersByTime(10_000);
      expect(stormGain.gain!.value).toBeCloseTo(before, 6);

      controller.dispose();
      expect(vi.getTimerCount()).toBe(0);
    } finally {
      setRainTextureUrlResolver(null);
      vi.useRealTimers();
    }
  });
});

describe('Etapa P5.2 · Transicoes suaves ao vivo sem quebrar OfflineAudioContext', () => {
  function createSpecAudioContext(options: { readonly offline?: boolean } = {}) {
    const gains: Array<{
      gain: {
        value: number;
        setValueAtTime: ReturnType<typeof vi.fn>;
        setTargetAtTime: ReturnType<typeof vi.fn>;
        cancelScheduledValues: ReturnType<typeof vi.fn>;
      };
    }> = [];
    const specParam = (initial = 0) => {
      const p = {
        value: initial,
        setValueAtTime: vi.fn((val: number) => {
          p.value = val;
        }),
        // Na Web Audio API real, setTargetAtTime agenda rampa e NAO altera .value sincronamente
        setTargetAtTime: vi.fn(),
        cancelScheduledValues: vi.fn(),
      };
      return p;
    };
    const node = <T extends Record<string, unknown>>(extra?: T) => ({
      connect: vi.fn((t: unknown) => t),
      disconnect: vi.fn(),
      ...(extra ?? ({} as T)),
    });
    const ctx = {
      sampleRate: 44100,
      currentTime: 2.5,
      destination: node(),
      createGain: vi.fn(() => {
        const g = node({ gain: specParam(1) });
        gains.push(g);
        return g;
      }),
      createBiquadFilter: vi.fn(() =>
        node({ type: 'lowpass', frequency: specParam(350), Q: specParam(1), gain: specParam(0) }),
      ),
      createConvolver: vi.fn(() => node({ buffer: null })),
      createWaveShaper: vi.fn(() => node({ curve: null, oversample: 'none' })),
      createStereoPanner: vi.fn(() => node({ pan: specParam(0) })),
      createOscillator: vi.fn(() =>
        node({ type: 'sine', frequency: specParam(440), start: vi.fn(), stop: vi.fn() }),
      ),
      createDynamicsCompressor: vi.fn(() =>
        node({
          threshold: specParam(-24),
          knee: specParam(30),
          ratio: specParam(12),
          attack: specParam(0.003),
          release: specParam(0.25),
        }),
      ),
      createBuffer: vi.fn((ch: number, len: number, sr: number) => {
        const channels = Array.from({ length: ch }, () => new Float32Array(len));
        return {
          numberOfChannels: ch,
          length: len,
          sampleRate: sr,
          duration: len / sr,
          getChannelData: (idx: number) => channels[idx]!,
        };
      }),
      ...(options.offline ? { startRendering: vi.fn() } : {}),
    };
    return {
      context: ctx as unknown as BaseAudioContext,
      source: node() as unknown as AudioNode,
      destination: ctx.destination as unknown as AudioNode,
      gains,
    };
  }

  it('usa setValueAtTime no boot, suaviza trocas ao vivo sem degrau e mantem instantaneo no OfflineAudioContext', () => {
    const live = createSpecAudioContext({ offline: false });
    const liveCtrl = new AudioGraphController(
      live.context,
      live.source,
      live.destination,
      getPresetById('slowed-reverb').settings,
    );

    // bypassGain (0) e activeGain (1)
    const bypassGain = live.gains[0]!;
    const activeGain = live.gains[1]!;
    expect(bypassGain.gain.setTargetAtTime).not.toHaveBeenCalled();
    expect(activeGain.gain.setTargetAtTime).not.toHaveBeenCalled();
    expect(bypassGain.gain.value).toBe(0);
    expect(activeGain.gain.value).toBe(1);

    // Ao alternar para A/B (bypass), agenda rampa suave sem snap instantaneo em .value
    bypassGain.gain.setValueAtTime.mockClear();
    activeGain.gain.setValueAtTime.mockClear();
    liveCtrl.applySettings(getPresetById('normal').settings);

    expect(bypassGain.gain.cancelScheduledValues).toHaveBeenCalledWith(2.5);
    expect(bypassGain.gain.setTargetAtTime).toHaveBeenCalledWith(
      1,
      2.5,
      LIVE_PARAM_SMOOTH_TIME_CONSTANT,
    );
    expect(activeGain.gain.setTargetAtTime).toHaveBeenCalledWith(
      0,
      2.5,
      LIVE_PARAM_SMOOTH_TIME_CONSTANT,
    );
    expect(bypassGain.gain.setValueAtTime).not.toHaveBeenCalled();
    expect(activeGain.gain.setValueAtTime).not.toHaveBeenCalled();
    expect(bypassGain.gain.value).toBe(0);

    liveCtrl.dispose();

    // Em contexto offline, mesmo após init continua usando setValueAtTime exato
    const offline = createSpecAudioContext({ offline: true });
    const offCtrl = new AudioGraphController(
      offline.context,
      offline.source,
      offline.destination,
      getPresetById('slowed-reverb').settings,
    );
    const offBypass = offline.gains[0]!;
    offBypass.gain.setValueAtTime.mockClear();
    offCtrl.applySettings(getPresetById('normal').settings);
    expect(offBypass.gain.setTargetAtTime).not.toHaveBeenCalled();
    expect(offBypass.gain.setValueAtTime).toHaveBeenCalledWith(1, 2.5);
    offCtrl.dispose();
  });
});
