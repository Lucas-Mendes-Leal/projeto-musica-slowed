import { describe, expect, it, vi } from 'vitest';
import { getPresetById } from '@slowcore/audio-presets';
import {
  MediaController,
  isAudioLockedByOrigin,
  type MediaAudioContextLike,
  type SharedMediaSourceLike,
} from '../../src/content/mediaController.js';

function createMockVideoElement() {
  const listeners = new Map<string, Set<() => void>>();

  const element = {
    playbackRate: 1,
    preservesPitch: true,
    webkitPreservesPitch: true,
    addEventListener: vi.fn((type: string, cb: () => void) => {
      let set = listeners.get(type);
      if (!set) {
        set = new Set();
        listeners.set(type, set);
      }
      set.add(cb);
    }),
    removeEventListener: vi.fn((type: string, cb: () => void) => {
      listeners.get(type)?.delete(cb);
    }),
    emit(type: string) {
      for (const cb of listeners.get(type) ?? []) {
        cb();
      }
    },
  };

  return element;
}

function createMockMediaAudioContext(initialState: AudioContextState = 'running') {
  let state: AudioContextState = initialState;
  const createMediaElementSource = vi.fn(() => ({
    connect: vi.fn((target: unknown) => target),
    disconnect: vi.fn(),
  }));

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

  const resume = vi.fn(async () => {
    state = 'running';
  });

  const close = vi.fn(async () => {
    state = 'closed';
  });

  const context = {
    sampleRate: 44100,
    currentTime: 0,
    get state() {
      return state;
    },
    destination: makeNode(),
    resume,
    close,
    createMediaElementSource,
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
        frequency: createParam(0.14),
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
    createBuffer: vi.fn((ch: number, len: number, sr: number) => {
      const data = Array.from({ length: ch }, () => new Float32Array(len));
      return {
        numberOfChannels: ch,
        length: len,
        sampleRate: sr,
        duration: len / sr,
        getChannelData: (c: number) => data[c]!,
      } as unknown as AudioBuffer;
    }),
  };

  return {
    context: context as unknown as MediaAudioContextLike,
    createMediaElementSource,
    resume,
    close,
  };
}

describe('MediaController', () => {
  it('usa anexacao preguicosa em bypass e conecta via WeakMap no maximo 1 vez por video', () => {
    const video = createMockVideoElement();
    const audioMock = createMockMediaAudioContext('running');
    const createAudioContext = vi.fn(() => audioMock.context);

    const controller = new MediaController({ createAudioContext });
    controller.attachTarget(video as unknown as HTMLVideoElement);

    // Em normal/bypass inicial, nao intercepta o <video>
    expect(createAudioContext).not.toHaveBeenCalled();
    expect(audioMock.createMediaElementSource).not.toHaveBeenCalled();
    expect(controller.getStatus().audioContextState).toBe('uninitialized');

    // Aplica 3 presets diferentes no mesmo <video>
    controller.applySettings(getPresetById('slowed-reverb').settings);
    controller.applySettings(getPresetById('nightcore').settings);
    controller.applySettings(getPresetById('ultra-slowed').settings);

    expect(createAudioContext).toHaveBeenCalledTimes(1);
    expect(audioMock.createMediaElementSource).toHaveBeenCalledTimes(1);
    expect(video.playbackRate).toBe(0.68);
    expect(video.preservesPitch).toBe(false);

    controller.dispose();
    expect(video.playbackRate).toBe(1);
    expect(video.preservesPitch).toBe(true);
    expect(audioMock.close).toHaveBeenCalledTimes(1);
  });

  it('reaplica taxa apos reset do player sem entrar em loop e retoma AudioContext suspenso no play', () => {
    const video = createMockVideoElement();
    const audioMock = createMockMediaAudioContext('suspended');

    const controller = new MediaController({
      createAudioContext: () => audioMock.context,
    });
    controller.attachTarget(video as unknown as HTMLVideoElement);
    controller.applySettings(getPresetById('slowed-reverb').settings);

    expect(audioMock.resume).toHaveBeenCalled();

    // Simula YouTube resetando velocidade ao trocar musica
    video.playbackRate = 1;
    video.preservesPitch = true;
    video.emit('loadedmetadata');
    expect(video.playbackRate).toBe(0.85);
    expect(video.preservesPitch).toBe(false);

    // Simula ratechange externo sem causar loop infinito
    video.playbackRate = 1.0;
    video.emit('ratechange');
    expect(video.playbackRate).toBe(0.85);

    video.emit('play');
    expect(video.playbackRate).toBe(0.85);

    controller.dispose();
  });

  it('ativa bypass temporario durante anuncio e restaura efeito ao terminar', () => {
    const video = createMockVideoElement();
    const audioMock = createMockMediaAudioContext('running');

    const controller = new MediaController({
      createAudioContext: () => audioMock.context,
    });
    controller.attachTarget(video as unknown as HTMLVideoElement);
    controller.applySettings(getPresetById('nightcore').settings);

    expect(video.playbackRate).toBe(1.28);
    expect(video.preservesPitch).toBe(false);

    controller.setAdPlaying(true);
    expect(video.playbackRate).toBe(1);
    expect(video.preservesPitch).toBe(true);
    expect(controller.getStatus().adPlaying).toBe(true);
    expect(controller.getStatus().settings.presetId).toBe('nightcore');

    controller.setAdPlaying(false);
    expect(video.playbackRate).toBe(1.28);
    expect(video.preservesPitch).toBe(false);
    expect(controller.getStatus().adPlaying).toBe(false);

    controller.dispose();
  });

  it('aplica velocidade/tom sem interceptar AudioContext quando rateOnlyMode esta ativo', () => {
    const video = createMockVideoElement();
    const createAudioContext = vi.fn(() => createMockMediaAudioContext('running').context);

    const controller = new MediaController({ createAudioContext });
    controller.setRateOnlyMode(true);
    controller.attachTarget(video as unknown as HTMLVideoElement);
    controller.applySettings(getPresetById('slowed-reverb').settings);

    expect(createAudioContext).not.toHaveBeenCalled();
    expect(video.playbackRate).toBe(0.85);
    expect(video.preservesPitch).toBe(false);
    expect(controller.getStatus().audioContextState).toBe('uninitialized');

    controller.dispose();
  });

  it('preserva velocidade 2x nativa do YouTube quando extensao esta desligada, em normal, apos desativar ou em preset 1.00x', () => {
    const video = createMockVideoElement();
    const audioMock = createMockMediaAudioContext('running');
    const controller = new MediaController({
      createAudioContext: () => audioMock.context,
    });

    // 1. Extensao em bypass inicial (Normal/desligada) nao bloqueia 2x nativo
    video.playbackRate = 2;
    controller.attachTarget(video as unknown as HTMLVideoElement);
    expect(video.playbackRate).toBe(2);

    video.emit('ratechange');
    video.emit('loadedmetadata');
    video.emit('play');
    expect(video.playbackRate).toBe(2);

    // 2. Ao ativar preset de velocidade (0.85x), controla a velocidade; ao voltar para normal, devolve 1x uma vez e libera 2x de novo
    controller.applySettings(getPresetById('slowed-reverb').settings);
    expect(video.playbackRate).toBe(0.85);

    controller.applySettings(getPresetById('normal').settings);
    expect(video.playbackRate).toBe(1);

    video.playbackRate = 2;
    video.emit('ratechange');
    video.emit('play');
    expect(video.playbackRate).toBe(2);

    // 3. Presets 1.00x com pitch preservado (Bass Boosted) tambem deixam o controle 2x do player livre
    controller.applySettings(getPresetById('bass-boost').settings);
    expect(video.playbackRate).toBe(2);
    video.emit('ratechange');
    expect(video.playbackRate).toBe(2);

    controller.dispose();
    // Dispose nao sobrescreve 2x quando nao estamos controlando playbackRate
    expect(video.playbackRate).toBe(2);
  });
});

describe('MediaController · religar o audio so depois de um clique', () => {
  function videoWithActivation(hasBeenActive: boolean) {
    const video = createMockVideoElement();
    return Object.assign(video, {
      ownerDocument: { defaultView: { navigator: { userActivation: { hasBeenActive } } } },
    });
  }

  it('no autoplay sem clique nao tenta religar; depois do clique, religa', () => {
    for (const hasBeenActive of [false, true]) {
      const video = videoWithActivation(hasBeenActive);
      const audioMock = createMockMediaAudioContext('suspended');
      // o navegador recusa religar: o contexto continua suspenso
      audioMock.resume.mockImplementation(async () => undefined);
      const controller = new MediaController({ createAudioContext: () => audioMock.context });
      controller.attachTarget(video as unknown as HTMLVideoElement);
      controller.applySettings(getPresetById('slowed-reverb').settings);
      audioMock.resume.mockClear();

      video.emit('play');
      expect(audioMock.resume.mock.calls.length > 0).toBe(hasBeenActive);
      controller.dispose();
    }
  });

  it('no APK (WebView libera audio sem toque) continua religando sozinho', () => {
    const video = videoWithActivation(false);
    const audioMock = createMockMediaAudioContext('suspended');
    audioMock.resume.mockImplementation(async () => undefined);
    const controller = new MediaController({
      createAudioContext: () => audioMock.context,
      resumeOnlyAfterUserActivation: false,
    });
    controller.attachTarget(video as unknown as HTMLVideoElement);
    controller.applySettings(getPresetById('slowed-reverb').settings);
    audioMock.resume.mockClear();
    video.emit('play');
    expect(audioMock.resume).toHaveBeenCalled();
    controller.dispose();
  });
});

describe('MediaController · sites que seguram o som (Etapa 10.9)', () => {
  const slowed = getPresetById('slowed-reverb').settings;

  function createCrossOriginElement(source: string, crossOrigin: string | null = null) {
    return Object.assign(createMockVideoElement(), {
      src: source,
      currentSrc: source,
      crossOrigin,
      readyState: 4,
      ownerDocument: {
        defaultView: { location: { origin: 'https://artista.bandcamp.com' } },
      },
    });
  }

  it('arquivo de outro dominio sem CORS fica so com velocidade e tom, sem ficar mudo', () => {
    const media = createCrossOriginElement('https://cdn.exemplo.org/faixa.mp3');
    const createAudioContext = vi.fn();
    const controller = new MediaController({ createAudioContext });
    controller.attachTarget(media as unknown as HTMLAudioElement);
    controller.applySettings(slowed);

    expect(createAudioContext).not.toHaveBeenCalled();
    expect(media.playbackRate).toBe(0.85);
    expect(media.preservesPitch).toBe(false);
    expect(controller.getStatus().effectsLimited).toBe(true);
  });

  it('blob, mesmo dominio ou CORS aberto liberam os efeitos', () => {
    const locked = (src: string, cors: string | null = null) =>
      isAudioLockedByOrigin(
        createCrossOriginElement(src, cors) as unknown as HTMLMediaElement,
      );
    expect(locked('https://cdn.exemplo.org/faixa.mp3')).toBe(true);
    expect(locked('https://cdn.exemplo.org/faixa.mp3', 'anonymous')).toBe(false);
    expect(locked('https://artista.bandcamp.com/faixa.mp3')).toBe(false);
    expect(locked('blob:https://artista.bandcamp.com/123')).toBe(false);
    expect(locked('')).toBe(false);
  });

  it('se o site ja ligou o elemento e nao ha encaixe, mantem velocidade e tom sem quebrar', () => {
    const media = createMockVideoElement();
    const audioMock = createMockMediaAudioContext('running');
    audioMock.createMediaElementSource.mockImplementation(() => {
      throw new Error('InvalidStateError');
    });
    const controller = new MediaController({
      createAudioContext: () => audioMock.context,
    });
    controller.attachTarget(media as unknown as HTMLAudioElement);
    controller.applySettings(slowed);
    controller.applySettings(getPresetById('nightcore').settings);

    expect(audioMock.createMediaElementSource).toHaveBeenCalledTimes(1);
    expect(audioMock.close).toHaveBeenCalledTimes(1);
    expect(media.playbackRate).toBe(1.28);
    expect(controller.getStatus().effectsLimited).toBe(true);
  });

  it('encaixa os efeitos na ligacao do site e devolve tudo ao desligar', () => {
    const media = createMockVideoElement();
    const site = createMockMediaAudioContext('running');
    const input = { connect: vi.fn(), disconnect: vi.fn() };
    const output = { connect: vi.fn(), disconnect: vi.fn() };
    let shared: SharedMediaSourceLike | 'pending' = 'pending';
    const createAudioContext = vi.fn();
    const controller = new MediaController({
      createAudioContext,
      resolveSharedSource: () => shared,
    });
    controller.attachTarget(media as unknown as HTMLAudioElement);
    controller.applySettings(slowed);

    // antes de o site ligar o som: so velocidade, nunca uma ligacao nossa
    expect(media.playbackRate).toBe(0.85);
    expect(controller.getStatus().audioContextState).toBe('uninitialized');

    shared = {
      context: site.context,
      input: input as unknown as AudioNode,
      output: output as unknown as AudioNode,
    };
    controller.refreshSource();
    expect(input.disconnect).toHaveBeenCalledTimes(1);
    expect(input.connect).toHaveBeenCalled();
    expect(controller.getStatus().audioContextState).toBe('running');
    expect(controller.getStatus().effectsLimited).toBe(false);

    controller.dispose();
    expect(input.connect).toHaveBeenLastCalledWith(output);
    expect(site.close).not.toHaveBeenCalled();
    expect(createAudioContext).not.toHaveBeenCalled();
  });
});
