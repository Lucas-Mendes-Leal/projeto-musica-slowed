import { describe, expect, it, vi } from 'vitest';
import { getPresetById } from '@slowcore/audio-presets';
import { clearImpulseResponseCache } from '../../src/audio/impulseResponse.js';
import {
  LocalAudioPlayer,
  PLAY_MICRO_FADE_SECONDS,
  STOP_MICRO_FADE_SECONDS,
  createBrowserLocalStudioAdapter,
  type BrowserDecodeContextLike,
} from '../../src/local-studio/localPlayer.js';

interface MockSource {
  buffer: AudioBuffer | null;
  loop: boolean;
  loopStart: number;
  loopEnd: number;
  onended: (() => void) | null;
  playbackRate: { value: number };
  detune: { value: number };
  start: ReturnType<typeof vi.fn>;
  stop: ReturnType<typeof vi.fn>;
  connect: ReturnType<typeof vi.fn>;
  disconnect: ReturnType<typeof vi.fn>;
}

function createMockContext() {
  const sources: MockSource[] = [];
  const createParam = (initial = 0) => {
    const p = {
      value: initial,
      setValueAtTime: vi.fn((val: number) => {
        p.value = val;
      }),
      setTargetAtTime: vi.fn((val: number) => {
        p.value = val;
      }),
      linearRampToValueAtTime: vi.fn((val: number) => {
        p.value = val;
      }),
      cancelScheduledValues: vi.fn(),
    };
    return p;
  };
  const makeNode = (extra: Record<string, unknown> = {}) => ({
    connect: vi.fn((target: unknown) => target),
    disconnect: vi.fn(),
    ...extra,
  });

  const context = {
    sampleRate: 44100,
    currentTime: 0,
    state: 'running' as AudioContextState,
    destination: makeNode(),
    resume: vi.fn(async () => undefined),
    close: vi.fn(async () => undefined),
    createBufferSource: vi.fn(() => {
      const source: MockSource = {
        buffer: null,
        loop: false,
        loopStart: 0,
        loopEnd: 0,
        onended: null,
        playbackRate: { value: 1 },
        detune: { value: 0 },
        start: vi.fn(),
        stop: vi.fn(),
        connect: vi.fn((target: unknown) => target),
        disconnect: vi.fn(),
      };
      sources.push(source);
      return source;
    }),
    createGain: vi.fn(() => makeNode({ gain: createParam(1) })),
    createBiquadFilter: vi.fn(() =>
      makeNode({ type: 'lowpass', frequency: createParam(350), Q: createParam(1), gain: createParam(0) }),
    ),
    createConvolver: vi.fn(() => makeNode({ buffer: null })),
    createWaveShaper: vi.fn(() => makeNode({ curve: null, oversample: 'none' })),
    createStereoPanner: vi.fn(() => makeNode({ pan: createParam(0) })),
    createOscillator: vi.fn(() =>
      makeNode({ type: 'sine', frequency: createParam(0.14), start: vi.fn(), stop: vi.fn() }),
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
  return { context, sources };
}

function createBuffer(duration = 200): AudioBuffer {
  return { duration, length: duration * 44100, sampleRate: 44100, numberOfChannels: 2 } as unknown as AudioBuffer;
}

async function createPlayingPlayer(duration = 200) {
  const mock = createMockContext();
  const player = new LocalAudioPlayer(() => mock.context as never);
  player.applySettings(getPresetById('normal').settings);
  player.loadBuffer(createBuffer(duration));
  return { player, ...mock };
}

describe('LocalAudioPlayer · Repetir (Fase 10)', () => {
  it('"Repetir música" liga o loop nativo na faixa inteira', async () => {
    const { player, sources } = await createPlayingPlayer();
    player.setLoop({ repeatTrack: true, section: null, sectionActive: false });
    await player.play();

    const source = sources.at(-1)!;
    expect(source.loop).toBe(true);
    expect(source.loopStart).toBe(0);
    expect(source.loopEnd).toBe(200);
  });

  it('o trecho tem precedência e a posição dá a volta dentro dele', async () => {
    const { player, sources, context } = await createPlayingPlayer();
    player.setLoop({ repeatTrack: true, section: { start: 10, end: 30 }, sectionActive: true });
    await player.play();

    const source = sources.at(-1)!;
    expect(source.loop).toBe(true);
    expect(source.loopStart).toBe(10);
    expect(source.loopEnd).toBe(30);
    // começou fora (0:00), então foi para o início do trecho
    expect(source.start).toHaveBeenCalledWith(0, 10);

    context.currentTime = 15; // 10 + 15 = 25
    expect(player.getCurrentTime()).toBeCloseTo(25);
    context.currentTime = 25; // 10 + 25 = 35 → 10 + 5
    expect(player.getCurrentTime()).toBeCloseTo(15);
    context.currentTime = 65; // 10 + 65 = 75 → 10 + (45 % 20)
    expect(player.getCurrentTime()).toBeCloseTo(15);
  });

  it('ligar o trecho com a música fora dele vai para o início do trecho', async () => {
    const { player, sources, context } = await createPlayingPlayer();
    await player.play();
    context.currentTime = 50;

    player.setLoop({ repeatTrack: false, section: { start: 10, end: 30 }, sectionActive: true });

    const source = sources.at(-1)!;
    expect(sources).toHaveLength(2);
    expect(source.start).toHaveBeenCalledWith(0, 10);
    expect(source.loop).toBe(true);
  });

  it('ligar o trecho com a música dentro dele não interrompe', async () => {
    const { player, sources, context } = await createPlayingPlayer();
    await player.play();
    context.currentTime = 15;

    player.setLoop({ repeatTrack: false, section: { start: 10, end: 30 }, sectionActive: true });

    expect(sources).toHaveLength(1);
    expect(sources[0]!.loop).toBe(true);
    expect(player.getCurrentTime()).toBeCloseTo(15);
  });

  it('desligar a repetição tocando segue normal até o fim', async () => {
    const { player, sources, context } = await createPlayingPlayer();
    player.setLoop({ repeatTrack: false, section: { start: 10, end: 30 }, sectionActive: true });
    await player.play();
    context.currentTime = 25; // posição 15 (deu a volta)

    player.setLoop({ repeatTrack: false, section: { start: 10, end: 30 }, sectionActive: false });

    const source = sources.at(-1)!;
    expect(source.loop).toBe(false);
    expect(player.getCurrentTime()).toBeCloseTo(15);
    context.currentTime = 30;
    expect(player.getCurrentTime()).toBeCloseTo(20);
  });

  it('marcado mas desligado, toca sem loop', async () => {
    const { player, sources } = await createPlayingPlayer();
    player.setLoop({ repeatTrack: false, section: { start: 10, end: 30 }, sectionActive: false });
    await player.play();
    expect(sources.at(-1)!.loop).toBe(false);
    expect(sources.at(-1)!.start).toHaveBeenCalledWith(0, 0);
  });

  it('dar play depois do fim do trecho volta ao início dele; antes do início toca normal', async () => {
    const { player, sources } = await createPlayingPlayer();
    player.setLoop({ repeatTrack: false, section: { start: 10, end: 30 }, sectionActive: true });
    player.seek(5);
    await player.play();
    expect(sources.at(-1)!.start).toHaveBeenCalledWith(0, 5);

    player.pause();
    player.seek(100);
    await player.play();
    expect(sources.at(-1)!.start).toHaveBeenCalledWith(0, 10);
  });

  it('trecho além da duração da faixa é ajustado ao tamanho dela', async () => {
    const { player, sources } = await createPlayingPlayer(20);
    player.setLoop({ repeatTrack: false, section: { start: 15, end: 90 }, sectionActive: true });
    await player.play();
    expect(sources.at(-1)!.loopStart).toBe(15);
    expect(sources.at(-1)!.loopEnd).toBe(20);
  });
});

describe('LocalAudioPlayer · Sem silêncio e Transição suave (Etapa 14.1)', () => {
  it('rejeita faixa preparada acima de 10 min e inicia a próxima no onended sem silêncio nem onEnded', async () => {
    const { player, sources, context } = await createPlayingPlayer(120);
    expect(player.prepareNext({ id: 'longa', buffer: createBuffer(650) })).toBe(false);
    expect(player.getPreparedNextId()).toBeNull();

    const nextBuf = createBuffer(90);
    expect(player.prepareNext({ id: 'next-1', buffer: nextBuf })).toBe(true);
    expect(player.getPreparedNextId()).toBe('next-1');

    const onEnded = vi.fn();
    const onTransition = vi.fn();
    player.onEnded(onEnded);
    player.onPreparedTransition(onTransition);

    await player.play();
    const firstSource = sources[0]!;
    // 1 compressor do AudioGraph; a saída única (trava da soma do crossfade, pendência 18.P1)
    // não tem compressor: é só um WaveShaper.
    expect(context.createDynamicsCompressor).toHaveBeenCalledTimes(1);
    const shapersAfterFirst = context.createWaveShaper.mock.calls.length;

    // Simula fim natural da faixa atual
    firstSource.onended?.();

    expect(sources).toHaveLength(2);
    expect(sources[1]!.buffer).toBe(nextBuf);
    expect(sources[1]!.start).toHaveBeenCalledWith(0, 0);
    expect(onEnded).not.toHaveBeenCalled();
    expect(onTransition).toHaveBeenCalledWith({ id: 'next-1', crossfaded: false });
    expect(player.getPreparedNextId()).toBeNull();
    // Saída final única reutilizada entre trocas: só o novo AudioGraph cria nós
    expect(context.createDynamicsCompressor).toHaveBeenCalledTimes(2); // apenas +1 do novo AudioGraph
    expect(context.createWaveShaper.mock.calls.length - shapersAfterFirst).toBe(2); // saturação + trava do novo grafo
  });

  it('executa transição suave com único limiter final e respeita Repetir', async () => {
    vi.useFakeTimers();
    try {
      const { player, sources, context } = await createPlayingPlayer(100);
      player.setCrossfade({ enabled: true, durationSeconds: 4 });
      const nextBuf = createBuffer(100);
      player.prepareNext({ id: 'xfade-1', buffer: nextBuf });

      const onTransition = vi.fn();
      player.onPreparedTransition(onTransition);

      // Com Repetir ligado, transição suave não dispara
      player.setLoop({ repeatTrack: true, section: null, sectionActive: false });
      await player.play();
      context.currentTime = 97;
      vi.advanceTimersByTime(150);
      expect(sources).toHaveLength(1);
      expect(onTransition).not.toHaveBeenCalled();

      // Desligando Repetir e entrando na janela de 4 s -> crossfade começa
      player.setLoop({ repeatTrack: false, section: null, sectionActive: false });
      vi.advanceTimersByTime(150);

      expect(sources).toHaveLength(2);
      expect(sources[1]!.buffer).toBe(nextBuf);
      expect(sources[1]!.start).toHaveBeenCalledWith(0, 0);
      expect(onTransition).toHaveBeenCalledWith({ id: 'xfade-1', crossfaded: true });

      // Pausar durante crossfade encerra também a faixa que estava saindo
      player.pause();
      expect(sources[0]!.stop).toHaveBeenCalled();
      expect(sources[1]!.stop).toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });
});

describe('LocalAudioPlayer · Mesmo volume em todas (Etapa 14.2)', () => {
  it('aplica ganho pré-efeito para -14 LUFS (+6 dB max), alterna ao vivo e preserva A/B original', async () => {
    const mock = createMockContext();
    const player = new LocalAudioPlayer(() => mock.context as never);
    player.applySettings(getPresetById('normal').settings);

    // Música muito baixa (-26 LUFS) recebe no máximo +6 dB
    player.loadBuffer(createBuffer(120), -26);
    await player.play();
    const firstInputGain = mock.context.createGain.mock.results[0]!.value as {
      gain: { value: number };
    };
    expect(firstInputGain.gain.value).toBeCloseTo(Math.pow(10, 6 / 20), 4);

    // Desligar ao vivo volta o ganho de entrada para 1 sem pausar
    player.setLoudnessNormalization(false);
    expect(firstInputGain.gain.value).toBe(1);
    expect(player.getState().isPlaying).toBe(true);

    // Religar reaplica e Comparar A/B neutraliza durante original
    player.setLoudnessNormalization(true);
    expect(firstInputGain.gain.value).toBeCloseTo(Math.pow(10, 6 / 20), 4);
    player.setCompareOriginal(true);
    expect(firstInputGain.gain.value).toBe(1);
    player.setCompareOriginal(false);
    expect(firstInputGain.gain.value).toBeCloseTo(Math.pow(10, 6 / 20), 4);

    // Próxima faixa preparada (-8 LUFS -> -6 dB) assume seu próprio ganho na passagem direta
    const gainsBeforeNext = mock.context.createGain.mock.results.length;
    player.prepareNext({ id: 'loud-2', buffer: createBuffer(90), loudnessLufs: -8 });
    mock.sources[0]!.onended?.();
    const secondInputGain = mock.context.createGain.mock.results[gainsBeforeNext]!.value as {
      gain: { value: number };
    };
    expect(secondInputGain.gain.value).toBeCloseTo(Math.pow(10, -6 / 20), 4);
  });

  it('limita o ganho pre-efeito pelo pico da faixa (headroom) ao carregar e na proxima faixa (B2)', async () => {
    const mock = createMockContext();
    const player = new LocalAudioPlayer(() => mock.context as never);
    player.applySettings(getPresetById('normal').settings);

    // -22 LUFS pediria +6 dB, mas pico 0.85 (-1.41 dBFS) limita o ganho a ~ +0.41 dB
    player.loadBuffer(createBuffer(120), -22, 0.85);
    await player.play();
    const firstInputGain = mock.context.createGain.mock.results[0]!.value as {
      gain: { value: number };
    };
    expect(firstInputGain.gain.value).toBeLessThanOrEqual(Math.pow(10, 0.5 / 20));
    expect(firstInputGain.gain.value).toBeGreaterThan(1.03);

    const gainsBeforeNext = mock.context.createGain.mock.results.length;
    player.prepareNext({
      id: 'headroom-next',
      buffer: createBuffer(90),
      loudnessLufs: -19,
      peakLinear: 0.99,
    });
    mock.sources[0]!.onended?.();
    const nextInputGain = mock.context.createGain.mock.results[gainsBeforeNext]!.value as {
      gain: { value: number };
    };
    expect(nextInputGain.gain.value).toBe(1);
  });
});

describe('LocalAudioPlayer · Timer para dormir (Etapa 14.4)', () => {
  it('abaixa o ganho de saída por 20 s antes de pausar e restaura em seguida ou ao cancelar', async () => {
    vi.useFakeTimers();
    try {
      const mock = createMockContext();
      const player = new LocalAudioPlayer(() => mock.context as never);
      player.loadBuffer(createBuffer(180));
      await player.play();

      // startDeck cria inputGain (0), deckGain (1) e sleepGain (2, dentro do ensureMasterLimiter -> destination)
      const createdGains = mock.context.createGain.mock.results.map(
        (r) =>
          r.value as {
            connect: ReturnType<typeof vi.fn>;
            gain: { value: number; linearRampToValueAtTime: ReturnType<typeof vi.fn> };
          },
      );
      const sleepGain = createdGains[2]!;
      expect(sleepGain.connect).toHaveBeenCalledWith(mock.context.destination);
      expect(sleepGain.gain.value).toBe(1);

      expect(player.sleepStop(20)).toBe(true);
      expect(sleepGain.gain.linearRampToValueAtTime).toHaveBeenCalledWith(0, 20);
      expect(player.getState().isPlaying).toBe(true);

      // Cancelar durante os 20 s devolve ganho = 1 e mantém tocando
      expect(player.cancelSleepFade()).toBe(true);
      expect(sleepGain.gain.value).toBe(1);
      vi.advanceTimersByTime(25_000);
      expect(player.getState().isPlaying).toBe(true);

      // Novo sleepStop até o fim: pausa após 20 s e restaura ganho para o próximo play
      expect(player.sleepStop(20)).toBe(true);
      vi.advanceTimersByTime(20_000);
      expect(player.getState().isPlaying).toBe(false);
      expect(sleepGain.gain.value).toBe(1);
    } finally {
      vi.useRealTimers();
    }
  });
});

describe('Etapa P3.1 · Cache de Reverb e Reuso do Decoder', () => {
  it('reaproveita Impulse Response em play, seek, pause/play e troca de faixa sem recriar AudioBuffer', async () => {
    clearImpulseResponseCache();
    const mock = createMockContext();
    const player = new LocalAudioPlayer(() => mock.context as never);
    player.applySettings(getPresetById('slowed-reverb').settings);

    player.loadBuffer(createBuffer(180));
    await player.play();
    expect(mock.context.createBuffer).toHaveBeenCalledTimes(1);

    player.seek(45);
    player.pause();
    await player.play();
    player.loadBuffer(createBuffer(210));
    await player.play();

    expect(mock.context.createBuffer).toHaveBeenCalledTimes(1);
    player.dispose();
  });

  it('reutiliza AudioContext de decodificacao entre faixas e recria apenas se fechado', async () => {
    const createdContexts: Array<{
      state: AudioContextState;
      decodeAudioData: ReturnType<typeof vi.fn>;
      close: ReturnType<typeof vi.fn>;
    }> = [];
    let shouldFailNext = false;

    const createDecodeContext = vi.fn((): BrowserDecodeContextLike => {
      const ctx = {
        state: 'running' as AudioContextState,
        decodeAudioData: vi.fn(async () => {
          if (shouldFailNext) {
            shouldFailNext = false;
            throw new Error('EncodingError');
          }
          return createBuffer(120);
        }),
        close: vi.fn(async () => undefined),
      };
      createdContexts.push(ctx);
      return ctx;
    });

    const adapter = createBrowserLocalStudioAdapter({ createDecodeContext });
    const fakeFile = {
      arrayBuffer: vi.fn(async () => new ArrayBuffer(16)),
    } as unknown as File;

    await adapter.decodeAudioFile(fakeFile);
    await adapter.decodeAudioBuffer!(new ArrayBuffer(16));
    expect(createDecodeContext).toHaveBeenCalledTimes(1);

    // Arquivo invalido nao derruba o decoder compartilhado para a proxima faixa
    shouldFailNext = true;
    await expect(adapter.decodeAudioBuffer!(new ArrayBuffer(8))).rejects.toThrow('EncodingError');
    await adapter.decodeAudioFile(fakeFile);
    expect(createDecodeContext).toHaveBeenCalledTimes(1);
    expect(createdContexts[0]!.decodeAudioData).toHaveBeenCalledTimes(4);
    expect(createdContexts[0]!.close).not.toHaveBeenCalled();

    // Se o navegador fechar o contexto, o adaptador cria um novo sob demanda
    createdContexts[0]!.state = 'closed';
    await adapter.decodeAudioBuffer!(new ArrayBuffer(8));
    expect(createDecodeContext).toHaveBeenCalledTimes(2);
  });
});

describe('Etapa P3.2 · Cadencia adaptativa de ticks', () => {
  it('reduz ticks para 500 ms em background/Playlists e acelera para 120 ms no Estúdio ou perto do crossfade', async () => {
    vi.useFakeTimers();
    try {
      const mock = createMockContext();
      const player = new LocalAudioPlayer(() => mock.context as never);
      player.applySettings(getPresetById('normal').settings);
      player.loadBuffer(createBuffer(200));

      const transitions: Array<{ id: string; crossfaded: boolean }> = [];
      player.onPreparedTransition((ev) => transitions.push(ev));

      let emissions = 0;
      player.onStateChange(() => {
        emissions += 1;
      });

      player.setHighFrequencyProgress(false);
      await player.play();

      // Modo economia (500 ms): 2.000 ms geram 4 ticks em vez de 16
      emissions = 0;
      await vi.advanceTimersByTimeAsync(2_000);
      expect(emissions).toBe(4);

      // Modo ativo no Estúdio (120 ms): 1.200 ms geram 10 ticks
      player.setHighFrequencyProgress(true);
      emissions = 0;
      await vi.advanceTimersByTimeAsync(1_200);
      expect(emissions).toBe(10);

      // Volta para 500 ms com crossfade de 4 s armado em t=193 s; ao cruzar 6 s restantes
      // (durationSeconds + 2 s de antecedência), promove automaticamente para 120 ms
      player.setCrossfade({ enabled: true, durationSeconds: 4 });
      player.prepareNext({ id: 'next-cf', buffer: createBuffer(120) });
      player.setHighFrequencyProgress(false);
      player.seek(193);
      await vi.advanceTimersByTimeAsync(0);

      mock.context.currentTime = 1.0;
      await vi.advanceTimersByTimeAsync(1_000); // t=194 (restam 6.0 s -> entra na janela de 120 ms)
      expect(transitions).toHaveLength(0);

      emissions = 0;
      for (let i = 0; i < 10; i++) {
        mock.context.currentTime += 0.12;
        await vi.advanceTimersByTimeAsync(120);
      }
      expect(emissions).toBe(10);

      for (let i = 0; i < 15; i++) {
        mock.context.currentTime += 0.12;
        await vi.advanceTimersByTimeAsync(120);
      }
      expect(transitions).toEqual([{ id: 'next-cf', crossfaded: true }]);

      player.dispose();
    } finally {
      vi.useRealTimers();
    }
  });
});

describe('Etapa P5.1 · AudioFocus duck suave', () => {
  it('reduz e restaura duckGain sem interferir em sleepGain nem em sleepStop', async () => {
    const mock = createMockContext();
    const player = new LocalAudioPlayer(() => mock.context as never);
    player.loadBuffer(createBuffer(180));

    // Permite aplicar duck antes de dar play e preserva no boot do grafo
    expect(player.setDuck(0.25)).toBe(true);
    await player.play();

    // startDeck cria inputGain (0), deckGain (1), sleepGain (2) e duckGain (3)
    const createdGains = mock.context.createGain.mock.results.map(
      (r) =>
        r.value as {
          connect: ReturnType<typeof vi.fn>;
          gain: {
            value: number;
            setTargetAtTime: ReturnType<typeof vi.fn>;
          };
        },
    );
    const sleepGain = createdGains[2]!;
    const duckGain = createdGains[3]!;
    expect(duckGain.connect).toHaveBeenCalledWith(sleepGain);
    expect(duckGain.gain.value).toBe(0.25);

    expect(player.setDuck(1)).toBe(true);
    expect(duckGain.gain.setTargetAtTime).toHaveBeenCalledWith(1, 0, 0.04);
    expect(sleepGain.gain.value).toBe(1);

    player.dispose();
    expect(player.setDuck(0.5)).toBe(false);
  });
});

describe('Etapa P5.2 · Transicoes sem estalos (LUFS, play, pause e seek)', () => {
  it('suaviza LUFS e A/B via setTargetAtTime sem degrau e aplica micro-fades em play/pause/seek', async () => {
    vi.useFakeTimers();
    try {
      const sources: MockSource[] = [];
      const createdGains: Array<{
        connect: ReturnType<typeof vi.fn>;
        disconnect: ReturnType<typeof vi.fn>;
        gain: {
          value: number;
          setValueAtTime: ReturnType<typeof vi.fn>;
          setTargetAtTime: ReturnType<typeof vi.fn>;
          linearRampToValueAtTime: ReturnType<typeof vi.fn>;
          cancelScheduledValues: ReturnType<typeof vi.fn>;
        };
      }> = [];

      const specParam = (initial = 0) => {
        const p = {
          value: initial,
          setValueAtTime: vi.fn((val: number) => {
            p.value = val;
          }),
          // Fiel a Web Audio real: setTargetAtTime/linearRamp agenda sem sobrescrever .value sincrono
          setTargetAtTime: vi.fn(),
          linearRampToValueAtTime: vi.fn(),
          cancelScheduledValues: vi.fn(),
        };
        return p;
      };
      const node = <T extends Record<string, unknown>>(extra?: T) => ({
        connect: vi.fn((target: unknown) => target),
        disconnect: vi.fn(),
        ...(extra ?? ({} as T)),
      });

      const ctx = {
        sampleRate: 44100,
        currentTime: 10,
        state: 'running' as AudioContextState,
        destination: node(),
        resume: vi.fn(async () => undefined),
        close: vi.fn(async () => undefined),
        createBufferSource: vi.fn(() => {
          const src: MockSource = {
            buffer: null,
            loop: false,
            loopStart: 0,
            loopEnd: 0,
            onended: null,
            playbackRate: { value: 1 },
            detune: { value: 0 },
            start: vi.fn(),
            stop: vi.fn(),
            connect: vi.fn((t: unknown) => t),
            disconnect: vi.fn(),
          };
          sources.push(src);
          return src;
        }),
        createGain: vi.fn(() => {
          const g = node({ gain: specParam(1) });
          createdGains.push(g);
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
        createBuffer: vi.fn((ch: number, len: number, sr: number) => ({
          numberOfChannels: ch,
          length: len,
          sampleRate: sr,
          duration: len / sr,
          getChannelData: () => new Float32Array(len),
        })),
      };

      const player = new LocalAudioPlayer(() => ctx as never);
      player.applySettings(getPresetById('normal').settings);
      player.loadBuffer(createBuffer(180), -26);
      await player.play();

      const inputGain = createdGains[0]!;
      const deckGain = createdGains[1]!;
      const expectedGain = Math.pow(10, 6 / 20);

      // Play inicia com micro-fade-in (0 -> 1 em PLAY_MICRO_FADE_SECONDS)
      expect(deckGain.gain.setValueAtTime).toHaveBeenCalledWith(0, 10);
      expect(deckGain.gain.linearRampToValueAtTime).toHaveBeenCalledWith(
        1,
        10 + PLAY_MICRO_FADE_SECONDS,
      );

      // Alternar -14 LUFS e Comparar A/B agenda rampa sem degrau brusco em .value
      expect(inputGain.gain.value).toBeCloseTo(expectedGain, 4);
      player.setLoudnessNormalization(false);
      expect(inputGain.gain.setTargetAtTime).toHaveBeenCalledWith(1, 10, 0.03);
      expect(inputGain.gain.value).toBeCloseTo(expectedGain, 4);

      player.setLoudnessNormalization(true);
      player.setCompareOriginal(true);
      expect(inputGain.gain.setTargetAtTime).toHaveBeenLastCalledWith(1, 10, 0.03);

      // Seek enquanto toca faz micro-fade-out no deck anterior + stop agendado e abre novo deck
      deckGain.gain.linearRampToValueAtTime.mockClear();
      player.seek(30);
      expect(deckGain.gain.linearRampToValueAtTime).toHaveBeenCalledWith(
        0,
        10 + STOP_MICRO_FADE_SECONDS,
      );
      expect(sources[0]!.stop).toHaveBeenCalledWith(10 + STOP_MICRO_FADE_SECONDS);
      await vi.advanceTimersByTimeAsync(0);
      expect(sources).toHaveLength(2);

      // Após 35 ms o deck retirado é desconectado com segurança
      vi.advanceTimersByTime(40);
      expect(sources[0]!.disconnect).toHaveBeenCalled();

      // Pause atualiza estado imediatamente e faz micro-fade-out limpo em dispose
      const secondDeckGain = createdGains.find(
        (g, idx) => idx > 1 && g.gain.linearRampToValueAtTime.mock.calls.length > 0,
      )!;
      player.pause();
      expect(player.getState().isPlaying).toBe(false);
      expect(secondDeckGain.gain.linearRampToValueAtTime).toHaveBeenCalledWith(
        0,
        10 + STOP_MICRO_FADE_SECONDS,
      );

      player.dispose();
      expect(sources[1]!.disconnect).toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });
});
