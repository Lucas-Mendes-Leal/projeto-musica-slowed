import { Profiler } from 'react';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import {
  combineAmbiencesForBubble,
  getPresetById,
  type AudioSettings,
  type CustomPreset,
  type SpectralProfile,
} from '@slowcore/audio-presets';
import type { PopupBridge } from '../../src/popup/api';
import type {
  CrossfadeConfig,
  LocalPlayerController,
  LocalPlayerState,
  LocalStudioAudioAdapter,
  PreparedNextTrack,
  PreparedTransitionEvent,
} from '../../src/local-studio/localPlayer';
import {
  LocalStudioApp,
  buildExportFilename,
} from '../../src/local-studio/LocalStudioApp';

function createFakeAudioBuffer(durationSeconds = 180): AudioBuffer {
  const sampleRate = 44100;
  const length = sampleRate * durationSeconds;
  const ch0 = new Float32Array(128).fill(0.5);
  const ch1 = new Float32Array(128).fill(-0.5);
  return {
    sampleRate,
    numberOfChannels: 2,
    length,
    duration: durationSeconds,
    getChannelData: (ch: number) => (ch === 0 ? ch0 : ch1),
  } as unknown as AudioBuffer;
}

function createMockPlayer() {
  let state: LocalPlayerState = {
    isPlaying: false,
    currentTime: 0,
    duration: 0,
    compareOriginal: false,
  };
  const listeners = new Set<(next: LocalPlayerState) => void>();
  const endedListeners = new Set<() => void>();
  const transitionListeners = new Set<(event: PreparedTransitionEvent) => void>();
  let preparedNext: PreparedNextTrack | null = null;
  let crossfadeConfig: CrossfadeConfig = { enabled: false, durationSeconds: 4 };

  const emit = () => {
    for (const cb of listeners) cb(state);
  };

  const loadBuffer = vi.fn((buffer: AudioBuffer) => {
    state = { ...state, duration: buffer.duration, currentTime: 0 };
    emit();
  });
  const applySettings = vi.fn();
  const setCompareOriginal = vi.fn((compareOriginal: boolean) => {
    state = { ...state, compareOriginal };
    emit();
  });
  const play = vi.fn(async () => {
    state = { ...state, isPlaying: true };
    emit();
  });
  const pause = vi.fn(() => {
    state = { ...state, isPlaying: false };
    emit();
  });
  const seek = vi.fn((seconds: number) => {
    state = { ...state, currentTime: seconds };
    emit();
  });
  const dispose = vi.fn();
  const setLoop = vi.fn();
  const prepareNext = vi.fn((next: PreparedNextTrack | null) => {
    preparedNext = next;
    return true;
  });
  const setCrossfade = vi.fn((cfg: CrossfadeConfig) => {
    crossfadeConfig = cfg;
  });
  const setLoudnessNormalization = vi.fn();
  const setHighFrequencyProgress = vi.fn();
  const sleepStop = vi.fn(() => true);
  const cancelSleepFade = vi.fn(() => true);

  const controller: LocalPlayerController = {
    loadBuffer,
    applySettings,
    setCompareOriginal,
    setLoudnessNormalization,
    setLoop,
    play,
    pause,
    seek,
    getCurrentTime: () => state.currentTime,
    getState: () => state,
    onStateChange: (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    onEnded: (listener) => {
      endedListeners.add(listener);
      return () => endedListeners.delete(listener);
    },
    prepareNext,
    getPreparedNextId: () => preparedNext?.id ?? null,
    setCrossfade,
    onPreparedTransition: (listener) => {
      transitionListeners.add(listener);
      return () => transitionListeners.delete(listener);
    },
    setHighFrequencyProgress,
    sleepStop,
    cancelSleepFade,
    dispose,
  };

  /** Simula a faixa chegando ao fim naturalmente. */
  const finishTrack = () => {
    if (preparedNext) {
      const next = preparedNext;
      preparedNext = null;
      state = { ...state, isPlaying: true, currentTime: 0, duration: next.buffer.duration };
      emit();
      for (const cb of transitionListeners) {
        cb({ id: next.id, crossfaded: crossfadeConfig.enabled });
      }
      return;
    }
    state = { ...state, isPlaying: false, currentTime: 0 };
    emit();
    for (const cb of endedListeners) cb();
  };

  return {
    controller,
    loadBuffer,
    applySettings,
    setCompareOriginal,
    play,
    pause,
    seek,
    setLoop,
    prepareNext,
    getPreparedNextId: () => preparedNext?.id ?? null,
    setCrossfade,
    setLoudnessNormalization,
    setHighFrequencyProgress,
    sleepStop,
    cancelSleepFade,
    finishTrack,
  };
}

function createMockAdapter(options?: {
  failDecode?: boolean;
  detectedBpm?: number | null;
  spectralProfile?: SpectralProfile | null;
}) {
  const fakeBuffer = createFakeAudioBuffer(180);
  const mockPlayer = createMockPlayer();
  const exportWav = vi.fn(async (_buffer: AudioBuffer, _settings: AudioSettings) => ({
    wavBuffer: new ArrayBuffer(44),
    durationSeconds: 214,
    peakBeforeNormalization: 0.72,
    peakAfterNormalization: 0.891,
  }));
  const downloadWav = vi.fn();

  const adapter: LocalStudioAudioAdapter = {
    decodeAudioFile: vi.fn(async () => {
      if (options?.failDecode) {
        throw new Error('decode failed');
      }
      return fakeBuffer;
    }),
    estimateBpm: vi.fn(() => ({
      bpm: options?.detectedBpm === undefined ? 128 : options.detectedBpm,
      confidence: 0.9,
    })),
    analyzeSpectral: vi.fn(() => options?.spectralProfile ?? null),
    extractWaveform: vi.fn(() => new Array<number>(100).fill(0.6)),
    exportWav,
    downloadWav,
    createPlayer: () => mockPlayer.controller,
  };

  return { adapter, mockPlayer, exportWav, downloadWav };
}

function createMockBridge(customPresets: CustomPreset[] = []): PopupBridge {
  return {
    async send() {
      return {
        state: {
          activeSettings: getPresetById('normal').settings,
          lastActivePresetId: 'slowed-reverb',
          perVideoSettings: {},
          customPresets,
        },
        tabStatus: {
          supported: false,
          platform: null,
          videoKey: null,
          trackTitle: null,
          hasVideoElement: false,
          adPlaying: false,
          audioContextState: 'uninitialized',
          rememberedForVideo: false,
          settings: getPresetById('normal').settings,
        },
      };
    },
  };
}

describe('LocalStudioApp', () => {
  it('renderiza dropzone inicial e selo 100% local no PC', () => {
    const { adapter } = createMockAdapter();
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    expect(
      screen.getByText(/100% no seu PC — nenhum arquivo sai do navegador/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Arraste sua música \(\.mp3, \.wav, \.flac\) aqui/i),
    ).toBeInTheDocument();
  });

  it('carrega arquivo, detecta BPM, ajusta ÷2 / ×2 e recalcula Modo Automatico', async () => {
    const user = userEvent.setup();
    const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 128 });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    const fileInput = screen.getByLabelText(/Selecionar arquivo de áudio local/i);
    const mp3File = new File(['dummy'], 'Minha Faixa.mp3', { type: 'audio/mpeg' });
    fireEvent.change(fileInput, { target: { files: [mp3File] } });

    await screen.findByText('Minha Faixa.mp3');
    expect(screen.getByText('~128 BPM')).toBeInTheDocument();
    expect(screen.getByText(/Ritmo médio \(128 BPM\)/i)).toBeInTheDocument();
    expect(mockPlayer.loadBuffer).toHaveBeenCalledTimes(1);

    await user.click(screen.getByRole('button', { name: /Dividir BPM por 2/i }));
    expect(screen.getByText('~64 BPM')).toBeInTheDocument();
    expect(screen.getByText(/Música já lenta \(64 BPM\)/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Multiplicar BPM por 2/i }));
    expect(screen.getByText('~128 BPM')).toBeInTheDocument();
    expect(screen.getByText(/Ritmo médio \(128 BPM\)/i)).toBeInTheDocument();
  });

  it('alterna presets, Modo Manual e Comparar A/B (Original vs Com efeito)', async () => {
    const user = userEvent.setup();
    const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 115 });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    const fileInput = screen.getByLabelText(/Selecionar arquivo de áudio local/i);
    fireEvent.change(fileInput, {
      target: { files: [new File(['dummy'], 'track.wav', { type: 'audio/wav' })] },
    });
    await screen.findByText('track.wav');

    await user.click(screen.getByRole('button', { name: /Nightcore/i }));
    expect(screen.getByText(/Nightcore calibrado/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^Manual$/i }));
    expect(screen.getByText(/Modo Manual ativo/i)).toBeInTheDocument();

    const compareBtn = screen.getByRole('button', {
      name: /Comparar A\/B: COM EFEITO/i,
    });
    await user.click(compareBtn);
    expect(mockPlayer.setCompareOriginal).toHaveBeenCalledWith(true);
    expect(
      screen.getByRole('button', { name: /Comparar A\/B: ORIGINAL/i }),
    ).toBeInTheDocument();

    await user.click(
      screen.getByRole('button', { name: /Comparar A\/B: ORIGINAL/i }),
    );
    expect(mockPlayer.setCompareOriginal).toHaveBeenCalledWith(false);
  });

  it('exporta arquivo WAV normalizado em -1 dBTP com nome sanitizado', async () => {
    const user = userEvent.setup();
    const { adapter, exportWav, downloadWav } = createMockAdapter({ detectedBpm: 120 });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    const fileInput = screen.getByLabelText(/Selecionar arquivo de áudio local/i);
    fireEvent.change(fileInput, {
      target: {
        files: [new File(['dummy'], 'Meu Som: Demo?.mp3', { type: 'audio/mpeg' })],
      },
    });
    await screen.findByText('Meu Som: Demo?.mp3');

    await user.click(
      screen.getByRole('button', { name: /Baixar versão pronta \(\.WAV\)/i }),
    );

    await waitFor(() => {
      expect(exportWav).toHaveBeenCalledTimes(1);
      expect(downloadWav).toHaveBeenCalledTimes(1);
    });

    expect(downloadWav.mock.calls[0]?.[1]).toBe(
      'Meu-Som--Demo--slowed-reverb.wav',
    );
    expect(buildExportFilename('Meu Som: Demo?.mp3', 'slowed-reverb')).toBe(
      'Meu-Som--Demo--slowed-reverb.wav',
    );
    expect(screen.getByText(/normalizado em -1 dBTP/i)).toBeInTheDocument();
  });

  it('exibe mensagem amigavel se nao conseguir decodificar o arquivo', async () => {
    const { adapter } = createMockAdapter({ failDecode: true });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    const fileInput = screen.getByLabelText(/Selecionar arquivo de áudio local/i);
    fireEvent.change(fileInput, {
      target: {
        files: [new File(['broken'], 'corrompido.mp3', { type: 'audio/mpeg' })],
      },
    });

    await screen.findByRole('alert');
    expect(
      screen.getByText(/Verifique se é um MP3, WAV ou FLAC válido/i),
    ).toBeInTheDocument();
  });

  it('oferece navegacao por teclado na waveform e painel manual expandido no estudio', async () => {
    const user = userEvent.setup();
    const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    const toggleManualBtn = screen.getByRole('button', {
      name: /Ajuste fino \(Manual\)/i,
    });
    expect(toggleManualBtn).toHaveAttribute('aria-expanded', 'true');
    expect(toggleManualBtn).toHaveAttribute('aria-controls', 'manual-controls-panel');
    expect(screen.getByLabelText(/Corte de graves/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Ambiente' }));
    expect(screen.getByRole('button', { name: /Lo-Fi Vinil.*Vinil quente/i })).toBeInTheDocument();

    const fileInput = screen.getByLabelText(/Selecionar arquivo de áudio local/i);
    fireEvent.change(fileInput, {
      target: {
        files: [new File(['dummy'], 'teclado.mp3', { type: 'audio/mpeg' })],
      },
    });
    await screen.findByText('teclado.mp3');

    const slider = screen.getByRole('slider', { name: /Posição da música/i });
    expect(slider).toHaveAttribute('aria-valuetext', '00:00 de 03:00');

    slider.focus();
    fireEvent.keyDown(slider, { key: 'ArrowRight' });
    fireEvent.keyDown(slider, { key: 'End' });
    fireEvent.keyDown(slider, { key: 'Home' });

    expect(mockPlayer.seek).toHaveBeenNthCalledWith(1, 5);
    expect(mockPlayer.seek).toHaveBeenNthCalledWith(2, 180);
    expect(mockPlayer.seek).toHaveBeenNthCalledWith(3, 0);
  });

  it('adapta recomendacao automatica com analise espectral do arquivo local', async () => {
    const { adapter } = createMockAdapter({
      detectedBpm: 110,
      spectralProfile: {
        subBassPct: 64,
        muddinessPct: 14,
        sibilancePct: 0.3,
        brightnessHz: 1700,
      },
    });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    const fileInput = screen.getByLabelText(/Selecionar arquivo de áudio local/i);
    fireEvent.change(fileInput, {
      target: { files: [new File(['dummy'], 'phonk-pesado.mp3', { type: 'audio/mpeg' })] },
    });

    await screen.findByText('phonk-pesado.mp3');
    expect(screen.getByText(/Subgrave intenso contido para evitar saturação/i)).toBeInTheDocument();
  });
  it('carrega varias musicas em fila, mostra a faixa atual e troca mantendo o preset ativo', async () => {
    const user = userEvent.setup();
    const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    const fileInput = screen.getByLabelText(/Selecionar arquivo de áudio local/i);
    expect(fileInput).toHaveAttribute('multiple');
    fireEvent.change(fileInput, {
      target: {
        files: [
          new File(['a'], 'faixa-sintetica-1.wav', { type: 'audio/wav' }),
          new File(['b'], 'faixa-sintetica-2.mp3', { type: 'audio/mpeg' }),
          new File(['c'], 'anotacoes.txt', { type: 'text/plain' }),
          new File(['d'], 'faixa-sintetica-3.flac', { type: 'audio/flac' }),
        ],
      },
    });

    await screen.findByRole('heading', { name: 'faixa-sintetica-1.wav' });
    expect(screen.getByText('Fila (3 faixas)')).toBeInTheDocument();
    const list = screen.getByRole('list', { name: /Faixas na fila/i });
    expect(within(list).getAllByRole('listitem')).toHaveLength(3);
    const current = within(list).getByRole('button', { current: true });
    expect(current).toHaveTextContent('1. faixa-sintetica-1.wav');
    expect(current).toHaveTextContent(/Faixa atual · 0\.\d{2}x/);
    expect(screen.getByRole('button', { name: /Anterior/i })).toBeDisabled();

    // Escolhe Nightcore antes de trocar de faixa
    await user.click(screen.getByRole('button', { name: /Nightcore/i }));
    expect(screen.getByText(/Nightcore calibrado/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Próxima/i }));
    await screen.findByRole('heading', { name: 'faixa-sintetica-2.mp3' });
    expect(mockPlayer.loadBuffer).toHaveBeenCalledTimes(2);
    expect(screen.getByText(/Nightcore calibrado/i)).toBeInTheDocument();
    const lastSettings = mockPlayer.applySettings.mock.calls.at(-1)?.[0] as AudioSettings;
    expect(lastSettings.presetId).toBe('nightcore');
    expect(
      within(list).getByRole('button', { current: true }),
    ).toHaveTextContent('2. faixa-sintetica-2.mp3');
  });

  it('avanca sozinho para a proxima faixa ao terminar e para no fim da fila', async () => {
    const user = userEvent.setup();
    const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
      target: {
        files: [
          new File(['a'], 'primeira.wav', { type: 'audio/wav' }),
          new File(['b'], 'segunda.wav', { type: 'audio/wav' }),
        ],
      },
    });
    await screen.findByRole('heading', { name: 'primeira.wav' });

    await user.click(screen.getByRole('button', { name: /Tocar fila/i }));
    expect(mockPlayer.play).toHaveBeenCalledTimes(1);

    act(() => mockPlayer.finishTrack());
    await screen.findByRole('heading', { name: 'segunda.wav' });
    await waitFor(() => expect(mockPlayer.play).toHaveBeenCalledTimes(2));
    expect(mockPlayer.loadBuffer).toHaveBeenCalledTimes(2);

    // Ultima faixa: termina sem recarregar nada
    act(() => mockPlayer.finishTrack());
    expect(mockPlayer.loadBuffer).toHaveBeenCalledTimes(2);
    expect(screen.getByRole('button', { name: /Próxima/i })).toBeDisabled();
  });

  it('adiciona musicas ao fim da fila sem interromper a faixa atual e permite reorganizar', async () => {
    const user = userEvent.setup();
    const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
      target: { files: [new File(['a'], 'atual.mp3', { type: 'audio/mpeg' })] },
    });
    await screen.findByRole('heading', { name: 'atual.mp3' });
    expect(screen.getByText('Fila (1 faixa)')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/Adicionar músicas à fila/i), {
      target: {
        files: [
          new File(['b'], 'extra-1.mp3', { type: 'audio/mpeg' }),
          new File(['c'], 'extra-2.mp3', { type: 'audio/mpeg' }),
        ],
      },
    });
    expect(await screen.findByText('Fila (3 faixas)')).toBeInTheDocument();
    expect(mockPlayer.loadBuffer).toHaveBeenCalledTimes(1);

    await user.click(screen.getByRole('button', { name: 'Organizar' }));
    await user.click(screen.getByRole('button', { name: 'Descer faixa 2' }));
    const list = screen.getByRole('list', { name: /Faixas na fila/i });
    const rows = within(list).getAllByRole('listitem');
    expect(rows[1]).toHaveTextContent('2. extra-2.mp3');
    expect(rows[2]).toHaveTextContent('3. extra-1.mp3');

    expect(screen.getByRole('button', { name: 'Remover faixa 1 da fila' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Remover faixa 3 da fila' }));
    expect(screen.getByText('Fila (2 faixas)')).toBeInTheDocument();
  });
});

describe('LocalStudioApp · misturar velocidade com ambiente (Fase 6.3)', () => {
  it('mistura no modo Automatico, mantem ao trocar velocidade e poe a mistura no nome do WAV', async () => {
    const user = userEvent.setup();
    const { adapter, exportWav, downloadWav } = createMockAdapter({ detectedBpm: 120 });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
      target: { files: [new File(['dummy'], 'Faixa.mp3', { type: 'audio/mpeg' })] },
    });
    await screen.findByText('Faixa.mp3');

    const row = screen.getByRole('group', { name: 'Misturar com ambiente' });
    await user.click(within(row).getByRole('button', { name: 'Shopping Vazio' }));
    await waitFor(() => {
      expect(screen.getByTestId('mixed-preset-badge')).toHaveTextContent(
        'Slowed + Reverb + Shopping Vazio',
      );
    });

    await user.click(screen.getByRole('button', { name: /Nightcore.*1\.28x/i }));
    await waitFor(() => {
      expect(screen.getByTestId('mixed-preset-badge')).toHaveTextContent(
        'Nightcore + Shopping Vazio',
      );
    });

    await user.click(screen.getByRole('button', { name: /Baixar versão pronta \(\.WAV\)/i }));
    await waitFor(() => expect(downloadWav).toHaveBeenCalledTimes(1));
    expect(downloadWav.mock.calls[0]?.[1]).toBe('Faixa-nightcore+empty-mall.wav');
    const exported = exportWav.mock.calls[0]?.[1] as AudioSettings;
    expect(exported.ambienceId).toBe('empty-mall');
    expect(exported.reverbRoom).toBe('cathedral');
    expect(exported.presetId).toBe('nightcore');
  });

  it('Automatico com 2 ambientes: Bass Boosted + Chuva, com os dois no nome do WAV (Fase 7.4)', async () => {
    const user = userEvent.setup();
    const { adapter, exportWav, downloadWav } = createMockAdapter({ detectedBpm: 120 });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
      target: { files: [new File(['dummy'], 'Faixa.mp3', { type: 'audio/mpeg' })] },
    });
    await screen.findByText('Faixa.mp3');

    const row = screen.getByRole('group', { name: 'Misturar com ambiente' });
    await user.click(within(row).getByRole('button', { name: 'Chuva' }));
    await user.click(within(row).getByRole('button', { name: 'Bass Boosted' }));
    await waitFor(() => {
      expect(screen.getByTestId('mixed-preset-badge')).toHaveTextContent(
        'Slowed + Reverb + Bass Boosted + Chuva',
      );
    });
    expect(within(row).getByRole('button', { name: 'Fita Cassete' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );

    await user.click(screen.getByRole('button', { name: /Baixar versão pronta \(\.WAV\)/i }));
    await waitFor(() => expect(downloadWav).toHaveBeenCalledTimes(1));
    expect(downloadWav.mock.calls[0]?.[1]).toBe('Faixa-slowed-reverb+bass-boost+rain.wav');
    const exported = exportWav.mock.calls[0]?.[1] as AudioSettings;
    expect(exported.ambienceId).toBe('bass-boost');
    expect(exported.secondAmbienceId).toBe('rain');
    expect(exported.rainLevel).toBeGreaterThan(0);
    expect(exported.bassBoostDb).toBe(7);
  });

  it('nome do WAV sem mistura continua igual', () => {
    expect(buildExportFilename('Faixa.mp3', 'nightcore', null)).toBe('Faixa-nightcore.wav');
    expect(buildExportFilename('Faixa.mp3', 'nightcore', 'underwater')).toBe(
      'Faixa-nightcore+underwater.wav',
    );
    expect(buildExportFilename('Faixa.mp3', 'slowed-reverb', 'lofi', 'rain')).toBe(
      'Faixa-slowed-reverb+lofi+rain.wav',
    );
  });
});

describe('LocalStudioApp · Repetir (Fase 10)', () => {
  async function loadTwoTracks() {
    const user = userEvent.setup();
    const mocks = createMockAdapter({ detectedBpm: 120 });
    render(<LocalStudioApp audioAdapter={mocks.adapter} bridge={createMockBridge()} />);
    fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
      target: {
        files: [
          new File(['a'], 'primeira.wav', { type: 'audio/wav' }),
          new File(['b'], 'segunda.wav', { type: 'audio/wav' }),
        ],
      },
    });
    await screen.findByRole('heading', { name: 'primeira.wav' });
    return { user, ...mocks };
  }

  it('"Repetir música" ligado: a fila não avança no fim da faixa', async () => {
    const { user, mockPlayer } = await loadTwoTracks();
    await user.click(screen.getByRole('button', { name: /Tocar fila/i }));

    await user.click(screen.getByRole('button', { name: /Repetir música\s*Desligado/i }));
    expect(mockPlayer.setLoop).toHaveBeenLastCalledWith({
      repeatTrack: true,
      section: null,
      sectionActive: false,
    });

    act(() => mockPlayer.finishTrack());
    expect(screen.getByRole('heading', { name: 'primeira.wav' })).toBeInTheDocument();
    expect(mockPlayer.loadBuffer).toHaveBeenCalledTimes(1);
  });

  it('marca o trecho com o tempo atual, destaca na forma de onda e limpa ao trocar de faixa', async () => {
    const { user, mockPlayer } = await loadTwoTracks();

    act(() => mockPlayer.seek(12));
    await user.click(screen.getByRole('button', { name: /Trecho\s*Escolher/i }));
    await user.click(screen.getByRole('button', { name: /Marcar início/i }));
    act(() => mockPlayer.seek(34));
    await user.click(screen.getByRole('button', { name: /Marcar fim/i }));

    expect(mockPlayer.setLoop).toHaveBeenLastCalledWith({
      repeatTrack: false,
      section: { start: 12, end: 34 },
      sectionActive: true,
    });
    const region = screen.getByTestId('trecho-repetir');
    expect(region).toHaveAttribute('data-active', 'true');
    expect(screen.getByText(/\(repetindo\)/)).toBeInTheDocument();
    expect(screen.getByLabelText('Início')).toHaveValue('0:12');

    // trecho ligado também segura a fila
    act(() => mockPlayer.finishTrack());
    expect(mockPlayer.loadBuffer).toHaveBeenCalledTimes(1);

    await user.click(screen.getByRole('button', { name: /Próxima/i }));
    await screen.findByRole('heading', { name: 'segunda.wav' });
    expect(screen.queryByTestId('trecho-repetir')).toBeNull();
    expect(mockPlayer.setLoop).toHaveBeenLastCalledWith({
      repeatTrack: false,
      section: null,
      sectionActive: false,
    });
  });

  it('botão Repetir da notificação do app liga e desliga, e o app recebe o estado', async () => {
    const notifyRepeatState = vi.fn();
    const scope = globalThis as unknown as {
      SlowCoreAndroid?: { notifyRepeatState: typeof notifyRepeatState };
      __SLOWCORE_ANDROID_CONTROL__?: { toggleRepeat?: () => boolean };
    };
    scope.SlowCoreAndroid = { notifyRepeatState };
    try {
      await loadTwoTracks();
      expect(notifyRepeatState).toHaveBeenLastCalledWith(false);

      act(() => {
        expect(scope.__SLOWCORE_ANDROID_CONTROL__?.toggleRepeat?.()).toBe(true);
      });
      expect(screen.getByRole('button', { name: /Repetir música\s*Ligado/i })).toBeInTheDocument();
      expect(notifyRepeatState).toHaveBeenLastCalledWith(true);

      act(() => {
        scope.__SLOWCORE_ANDROID_CONTROL__?.toggleRepeat?.();
      });
      expect(screen.getByRole('button', { name: /Repetir música\s*Desligado/i })).toBeInTheDocument();
      expect(notifyRepeatState).toHaveBeenLastCalledWith(false);
    } finally {
      delete scope.SlowCoreAndroid;
    }
  });

  it('notificação: próxima, anterior e barrinha mexem no player e na fila', async () => {
    const notifyPlaybackDetails = vi.fn();
    const scope = globalThis as unknown as {
      SlowCoreAndroid?: { notifyPlaybackDetails: typeof notifyPlaybackDetails };
      __SLOWCORE_ANDROID_CONTROL__?: {
        next?: () => boolean;
        previous?: () => boolean;
        seekTo?: (seconds: number) => boolean;
      };
    };
    scope.SlowCoreAndroid = { notifyPlaybackDetails };
    const last = () => JSON.parse(notifyPlaybackDetails.mock.lastCall![0]);
    try {
      const { mockPlayer } = await loadTwoTracks();
      const control = () => scope.__SLOWCORE_ANDROID_CONTROL__!;
      expect(last()).toMatchObject({ canNext: true, canPrevious: true, playing: false });

      act(() => void control().seekTo?.(42));
      expect(mockPlayer.seek).toHaveBeenLastCalledWith(42);
      expect(last().positionMs).toBe(42000);

      // no meio da faixa, "anterior" volta ao começo em vez de trocar
      act(() => void control().previous?.());
      expect(mockPlayer.seek).toHaveBeenLastCalledWith(0);
      expect(mockPlayer.loadBuffer).toHaveBeenCalledTimes(1);

      act(() => void control().next?.());
      await screen.findByRole('heading', { name: 'segunda.wav' });
      await waitFor(() => expect(last()).toMatchObject({ canNext: false, playing: true }));
      expect(control().next?.()).toBe(false);

      act(() => void control().previous?.());
      await screen.findByRole('heading', { name: 'primeira.wav' });
    } finally {
      delete scope.SlowCoreAndroid;
    }
  });
});

describe('LocalStudioApp · Bolha troca efeito sem pausar (Etapa 11.1)', () => {
  it('setPreset e toggleAmbience trocam o efeito sem pausar, aceitam ambiente sem velocidade e ignoram IDs inválidos', async () => {
    const notifyEffectState = vi.fn();
    const scope = globalThis as unknown as {
      SlowCoreAndroid?: { notifyEffectState: typeof notifyEffectState };
      __SLOWCORE_ANDROID_CONTROL__?: {
        setPreset?: (id: string) => boolean;
        toggleAmbience?: (id: string) => boolean;
      };
    };
    scope.SlowCoreAndroid = { notifyEffectState };
    const lastEffect = () => JSON.parse(notifyEffectState.mock.lastCall![0]);

    try {
      const user = userEvent.setup();
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
        target: {
          files: [new File(['a'], 'faixa-sintetica.wav', { type: 'audio/wav' })],
        },
      });
      await screen.findByRole('heading', { name: 'faixa-sintetica.wav' });
      await user.click(screen.getByRole('button', { name: /Tocar fila/i }));
      expect(mockPlayer.play).toHaveBeenCalledTimes(1);
      mockPlayer.pause.mockClear();

      const control = () => scope.__SLOWCORE_ANDROID_CONTROL__!;
      expect(lastEffect()).toMatchObject({
        presetId: 'slowed-reverb',
        enabled: true,
        ambiences: [],
        effectsLimited: false,
      });

      act(() => {
        expect(control().setPreset?.('nightcore')).toBe(true);
      });
      await waitFor(() => {
        expect(lastEffect()).toMatchObject({
          presetId: 'nightcore',
          enabled: true,
          ambiences: [],
        });
      });
      expect(
        (mockPlayer.applySettings.mock.calls.at(-1)?.[0] as AudioSettings).presetId,
      ).toBe('nightcore');
      expect(mockPlayer.pause).not.toHaveBeenCalled();

      act(() => {
        expect(control().toggleAmbience?.('rain')).toBe(true);
      });
      await waitFor(() => {
        expect(lastEffect()).toMatchObject({
          presetId: 'nightcore',
          ambiences: ['rain'],
        });
      });
      expect(lastEffect().blockedAmbiences.underwater).toMatch(/debaixo d’água/i);
      const mixedSettings = mockPlayer.applySettings.mock.calls.at(-1)?.[0] as AudioSettings;
      expect(mixedSettings.presetId).toBe('nightcore');
      expect(mixedSettings.ambienceId).toBe('rain');
      expect(mockPlayer.pause).not.toHaveBeenCalled();

      // IDs inválidos, custom ou ambiente bloqueado devolvem false sem alterar o efeito
      expect(control().setPreset?.('nao-existe')).toBe(false);
      expect(control().setPreset?.('custom')).toBe(false);
      expect(control().toggleAmbience?.('invalido')).toBe(false);
      expect(control().toggleAmbience?.('underwater')).toBe(false);
      expect(lastEffect()).toMatchObject({
        presetId: 'nightcore',
        ambiences: ['rain'],
      });
      expect(mockPlayer.pause).not.toHaveBeenCalled();

      // Normal com ambiente fica só com o ambiente (sem velocidade), sem pausar
      act(() => {
        expect(control().setPreset?.('normal')).toBe(true);
      });
      await waitFor(() => {
        expect(lastEffect()).toMatchObject({
          presetId: 'normal',
          enabled: true,
          speed: 1,
          ambiences: ['rain'],
        });
      });

      // Tirar o último ambiente volta ao Normal desligado
      act(() => {
        expect(control().toggleAmbience?.('rain')).toBe(true);
      });
      await waitFor(() => {
        expect(lastEffect()).toMatchObject({ presetId: 'normal', enabled: false, ambiences: [] });
      });

      // Ambientes sem velocidade: 1, depois 2
      act(() => {
        expect(control().toggleAmbience?.('lofi')).toBe(true);
      });
      await waitFor(() => {
        expect(lastEffect()).toMatchObject({ presetId: 'normal', ambiences: ['lofi'] });
      });
      act(() => {
        expect(control().toggleAmbience?.('rain')).toBe(true);
      });
      await waitFor(() => {
        expect(lastEffect()).toMatchObject({
          presetId: 'normal',
          speed: 1,
          ambiences: ['lofi', 'rain'],
        });
      });
      expect(mockPlayer.applySettings).toHaveBeenLastCalledWith(
        combineAmbiencesForBubble('lofi', 'rain'),
      );

      // Escolher velocidade mantém os 2 ambientes
      act(() => {
        expect(control().setPreset?.('slowed-reverb')).toBe(true);
      });
      await waitFor(() => {
        expect(lastEffect()).toMatchObject({
          presetId: 'slowed-reverb',
          speed: 0.85,
          ambiences: ['lofi', 'rain'],
        });
      });
      expect(mockPlayer.pause).not.toHaveBeenCalled();
    } finally {
      delete scope.SlowCoreAndroid;
    }
  });
});

describe('LocalStudioApp · atalho e tela Playlists sem parar música (Etapa 12.3)', () => {
  it('troca para tela Playlists mantendo tocando e exibe o mini tocador com efeito', async () => {
    const switchTab = vi.fn();
    const scope = globalThis as unknown as {
      SlowCoreAndroid?: {
        getLocalScreen?: () => string;
        getPlaylistsJson?: () => string;
        getPersonalPlaylistJson?: () => string;
        getYoutubeDownloadStatusJson?: () => string;
        startYoutubeAudioDownload?: () => boolean;
        switchTab?: (tab: string) => void;
      };
      __SLOWCORE_SET_LOCAL_SCREEN__?: (screen: 'studio' | 'playlists') => void;
    };
    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'studio',
      getPlaylistsJson: () =>
        JSON.stringify([
          {
            id: 'favorites',
            name: 'Favoritas',
            color: '#EC4899',
            isFavorites: true,
            trackIds: [],
          },
        ]),
      getPersonalPlaylistJson: () => '[]',
      getYoutubeDownloadStatusJson: () => '',
      startYoutubeAudioDownload: () => true,
      switchTab,
    };

    try {
      const user = userEvent.setup();
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      // No Arquivo Local aparece o cartão de atalho
      expect(screen.getByText('Suas Playlists Offline')).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Abrir Playlists' })).toBeInTheDocument();

      fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
        target: {
          files: [new File(['a'], 'tema-sintetico.wav', { type: 'audio/wav' })],
        },
      });
      await screen.findByRole('heading', { name: 'tema-sintetico.wav' });
      await user.click(screen.getByRole('button', { name: /Tocar fila/i }));
      mockPlayer.pause.mockClear();

      act(() => {
        scope.__SLOWCORE_SET_LOCAL_SCREEN__?.('playlists');
      });

      expect(screen.getByRole('heading', { name: 'Playlists' })).toBeInTheDocument();
      expect(screen.queryByRole('heading', { name: 'Playlists Offline' })).not.toBeInTheDocument();
      expect(mockPlayer.pause).not.toHaveBeenCalled();

      const mini = screen.getByLabelText('Tocador em execução');
      expect(within(mini).getByText('tema-sintetico')).toBeInTheDocument();
      expect(within(mini).getByText(/Slowed \+ Reverb · 0\.\d{2}x/i)).toBeInTheDocument();

      // Clicar no mini tocador volta para os efeitos sem pausar
      await user.click(within(mini).getByRole('button', { name: /Abrir efeitos/i }));
      expect(switchTab).toHaveBeenCalledWith('local');
      expect(screen.getByRole('heading', { name: 'tema-sintetico.wav' })).toBeInTheDocument();
      expect(mockPlayer.pause).not.toHaveBeenCalled();
    } finally {
      delete scope.SlowCoreAndroid;
    }
  });

  it('no shell Android separa Player, Estúdio (editor) e Playlists com Bolha no topo sem parar o som (Etapa D1.1)', async () => {
    const switchTab = vi.fn();
    const openFloatingBubble = vi.fn(() => true);
    const closeFloatingBubble = vi.fn(() => true);
    const scope = globalThis as unknown as {
      SlowCoreAndroid?: {
        getLocalScreen?: () => string;
        getPlaylistsJson?: () => string;
        getPersonalPlaylistJson?: () => string;
        getYoutubeDownloadStatusJson?: () => string;
        startYoutubeAudioDownload?: () => boolean;
        openFloatingBubble?: () => boolean;
        closeFloatingBubble?: () => boolean;
        isFloatingBubbleRunning?: () => boolean;
        switchTab?: (tab: string) => void;
      };
      __SLOWCORE_SET_LOCAL_SCREEN__?: (screen: 'studio' | 'playlists' | 'editor') => void;
    };
    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'studio',
      getPlaylistsJson: () => '[]',
      getPersonalPlaylistJson: () => '[]',
      getYoutubeDownloadStatusJson: () => '',
      startYoutubeAudioDownload: () => true,
      openFloatingBubble,
      closeFloatingBubble,
      isFloatingBubbleRunning: () => false,
      switchTab,
    };

    try {
      const user = userEvent.setup();
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      // No Player: topo mobile com Bolha em 1 toque, sem seção de edição nem textos de PC
      expect(screen.getByRole('heading', { name: 'Player' })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Ligar Bolha Flutuante' })).toBeInTheDocument();
      expect(screen.queryByText(/100% no seu PC/i)).not.toBeInTheDocument();
      expect(screen.queryByText(/Modo de processamento/i)).not.toBeInTheDocument();

      fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
        target: {
          files: [new File(['a'], 'faixa-shell.wav', { type: 'audio/wav' })],
        },
      });
      await screen.findByRole('heading', { name: 'faixa-shell' });
      expect(screen.queryByText(/Baixar versão pronta/i)).not.toBeInTheDocument();
      expect(screen.queryByText(/Suas Playlists Offline/i)).not.toBeInTheDocument();
      expect(screen.queryByLabelText(/Ajustar BPM manualmente/i)).not.toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Letra' })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Fila (1)' })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Mais' })).toBeInTheDocument();

      await user.click(screen.getByRole('button', { name: 'Tocar' }));
      mockPlayer.pause.mockClear();

      // Abrir Estúdio pela pílula do efeito muda para a tela 'editor' sem pausar
      await user.click(screen.getByRole('button', { name: 'Abrir Estúdio' }));
      expect(switchTab).toHaveBeenCalledWith('studio');
      expect(screen.getByRole('heading', { name: 'Estúdio' })).toBeInTheDocument();
      expect(screen.getByRole('tab', { name: 'Presets' })).toHaveAttribute('aria-selected', 'true');
      expect(screen.getByRole('button', { name: 'Salvar preset' })).toBeInTheDocument();
      expect(screen.getByLabelText('Tocador em execução')).toBeInTheDocument();

      // Sub-aba Ajuste tem Modo + BPM
      await user.click(screen.getByRole('tab', { name: 'Ajuste' }));
      expect(screen.getByText(/Modo de processamento/i)).toBeInTheDocument();
      expect(screen.getByLabelText('Ajustar BPM manualmente')).toBeInTheDocument();

      // Sub-aba Exportar tem A/B, Mesmo volume e WAV
      await user.click(screen.getByRole('tab', { name: 'Exportar' }));
      expect(screen.getByRole('button', { name: /Comparar A\/B/i })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Mesmo volume em todas' })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: /Baixar versão pronta/i })).toBeInTheDocument();
      expect(mockPlayer.pause).not.toHaveBeenCalled();

      // Alternar para Playlists via callback nativo mostra MobileTopBar no topo
      act(() => {
        scope.__SLOWCORE_SET_LOCAL_SCREEN__?.('playlists');
      });
      expect(screen.getByRole('heading', { name: 'Playlists' })).toBeInTheDocument();
      expect(screen.queryByRole('heading', { name: 'Playlists Offline' })).not.toBeInTheDocument();
      expect(mockPlayer.pause).not.toHaveBeenCalled();
    } finally {
      delete scope.SlowCoreAndroid;
    }
  });
});

describe('LocalStudioApp · Dentro da playlist (Etapa 12.4)', () => {
  it('aplica efeito oficial + ambientes ou personalizado da playlist e alterna aleatório sem pausar', async () => {
    const customSaved: CustomPreset = {
      id: 'custom-lofi-suave',
      name: 'Meu Slowed',
      family: 'slowed',
      createdAt: '2026-12-12T00:00:00.000Z',
      settings: {
        ...getPresetById('slowed-reverb').settings,
        presetId: 'custom',
        speed: 0.81,
      },
    };

    const tracks = [
      {
        id: 'yt-1',
        title: 'Faixa Alfa',
        author: 'Canal Teste',
        durationSeconds: 180,
        sourceUrl: 'https://www.youtube.com/watch?v=1',
        videoId: '1',
        fileName: 'yt_1.opus',
        mimeType: 'audio/ogg',
        sizeBytes: 1_500_000,
        addedAtMs: 1_000,
        audioUrl: 'https://appassets.androidplatform.net/playlist/yt_1.opus',
        thumbnailUrl: 'https://appassets.androidplatform.net/playlist/t1.jpg',
        audioBitrateKbps: 160,
      },
      {
        id: 'yt-2',
        title: 'Faixa Beta',
        author: 'Canal Teste',
        durationSeconds: 200,
        sourceUrl: 'https://www.youtube.com/watch?v=2',
        videoId: '2',
        fileName: 'yt_2.opus',
        mimeType: 'audio/ogg',
        sizeBytes: 1_800_000,
        addedAtMs: 2_000,
        audioUrl: 'https://appassets.androidplatform.net/playlist/yt_2.opus',
        thumbnailUrl: 'https://appassets.androidplatform.net/playlist/t2.jpg',
        audioBitrateKbps: 256,
      },
    ];

    const playlists = [
      {
        id: 'favorites',
        name: 'Favoritas',
        color: '#EC4899',
        isFavorites: true,
        effect: { presetId: 'custom', customPresetId: 'custom-lofi-suave', ambiences: ['rain'] },
        trackIds: ['yt-1', 'yt-2'],
      },
      {
        id: 'pl-combo',
        name: 'Madrugada Chuva',
        color: '#8B5CF6',
        isFavorites: false,
        effect: { presetId: 'super-slowed', ambiences: ['bass-boost', 'rain'] },
        trackIds: ['yt-1', 'yt-2'],
      },
      {
        id: 'pl-ambientes',
        name: 'Ambientes Puros',
        color: '#06B6D4',
        isFavorites: false,
        effect: { presetId: 'normal', ambiences: ['lofi', 'rain'] },
        trackIds: ['yt-1', 'yt-2'],
      },
    ];

    const scope = globalThis as unknown as {
      SlowCoreAndroid?: {
        getLocalScreen?: () => string;
        getPlaylistsJson?: () => string;
        getPersonalPlaylistJson?: () => string;
        getYoutubeDownloadStatusJson?: () => string;
        switchTab?: (tab: string) => void;
      };
    };

    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        blob: async () => new Blob(['audio'], { type: 'audio/ogg' }),
      })),
    );

    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'playlists',
      getPlaylistsJson: () => JSON.stringify(playlists),
      getPersonalPlaylistJson: () => JSON.stringify(tracks),
      getYoutubeDownloadStatusJson: () => '',
      switchTab: vi.fn(),
    };

    try {
      const user = userEvent.setup();
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge([customSaved])} />);

      await user.click(screen.getByRole('button', { name: /^Madrugada Chuva/i }));
      await user.click(screen.getByRole('button', { name: 'Tocar' }));

      await waitFor(() => {
        const mini = screen.getByLabelText('Tocador em execução');
        expect(within(mini).getByText(/Super Slowed \+ Bass Boosted \+ Chuva/i)).toBeInTheDocument();
      });

      mockPlayer.pause.mockClear();
      const miniForShuffle = screen.getByLabelText('Tocador em execução');
      await user.click(within(miniForShuffle).getByRole('button', { name: 'Mais ações do tocador' }));
      const shuffleBtn = screen.getByRole('button', { name: 'Ativar aleatório' });
      await user.click(shuffleBtn);
      expect(screen.getByRole('button', { name: 'Desativar aleatório' })).toHaveAttribute(
        'aria-pressed',
        'true',
      );
      expect(mockPlayer.pause).not.toHaveBeenCalled();

      await user.click(screen.getByRole('button', { name: 'Desativar aleatório' }));
      expect(screen.getByRole('button', { name: 'Ativar aleatório' })).toHaveAttribute(
        'aria-pressed',
        'false',
      );
      expect(mockPlayer.pause).not.toHaveBeenCalled();

      // Playlist com efeito personalizado salvo + ambiente
      await user.click(screen.getByRole('button', { name: 'Voltar para todas as playlists' }));
      await user.click(screen.getByRole('button', { name: /Tocar Favoritas/i }));

      await waitFor(() => {
        const mini = screen.getByLabelText('Tocador em execução');
        expect(within(mini).getByText(/Meu Slowed \+ Chuva · 0\.81x/i)).toBeInTheDocument();
      });

      await user.click(screen.getByRole('button', { name: /Tocar Ambientes Puros/i }));

      await waitFor(() => {
        const mini = screen.getByLabelText('Tocador em execução');
        expect(within(mini).getByText(/Lo-Fi Vinil \+ Chuva · 1\.00x/i)).toBeInTheDocument();
      });
      expect(mockPlayer.applySettings).toHaveBeenLastCalledWith(
        combineAmbiencesForBubble('lofi', 'rain'),
      );
    } finally {
      vi.unstubAllGlobals();
      delete scope.SlowCoreAndroid;
    }
  });
});

describe('LocalStudioApp · Rádio desta música (Etapa 13.1)', () => {
  it('envia videoId, nome/autor e efeito ativo para openTrackRadio no estúdio e na aba Playlists', async () => {
    const openTrackRadio = vi.fn(() => true);
    const tracks = [
      {
        id: 'yt-sint1',
        title: 'Brisa Sintética',
        author: 'Canal Demo',
        durationSeconds: 185,
        sourceUrl: 'https://www.youtube.com/watch?v=sintetico11',
        videoId: 'sintetico11',
        fileName: 'yt_sint1.opus',
        mimeType: 'audio/ogg',
        sizeBytes: 1_500_000,
        addedAtMs: 1_000,
        audioUrl: 'https://appassets.androidplatform.net/playlist/yt_sint1.opus',
        thumbnailUrl: 'https://appassets.androidplatform.net/playlist/t1.jpg',
        audioBitrateKbps: 160,
      },
    ];
    const scope = globalThis as unknown as {
      SlowCoreAndroid?: {
        getLocalScreen?: () => string;
        getPlaylistsJson?: () => string;
        getPersonalPlaylistJson?: () => string;
        getYoutubeDownloadStatusJson?: () => string;
        openTrackRadio?: (payloadJson: string) => boolean;
        switchTab?: (tab: string) => void;
      };
      __SLOWCORE_SET_LOCAL_SCREEN__?: (screen: 'studio' | 'playlists') => void;
    };
    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'studio',
      getPlaylistsJson: () =>
        JSON.stringify([
          {
            id: 'favorites',
            name: 'Favoritas',
            color: '#EC4899',
            isFavorites: true,
            trackIds: ['yt-sint1'],
          },
        ]),
      getPersonalPlaylistJson: () => JSON.stringify(tracks),
      getYoutubeDownloadStatusJson: () => '',
      openTrackRadio,
      switchTab: vi.fn(),
    };

    try {
      const user = userEvent.setup();
      const { adapter } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      // Arquivo local sem videoId envia título limpo + preset atual
      fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
        target: {
          files: [new File(['a'], 'trilha-local-demo.wav', { type: 'audio/wav' })],
        },
      });
      await screen.findByRole('heading', { name: 'trilha-local-demo.wav' });

      // Mistura Chuva no Slowed + Reverb ativo
      await user.click(screen.getByRole('button', { name: 'Chuva' }));
      await user.click(screen.getByRole('button', { name: 'Rádio desta música' }));

      expect(openTrackRadio).toHaveBeenLastCalledWith(
        JSON.stringify({
          videoId: null,
          title: 'trilha-local-demo',
          author: null,
          presetId: 'slowed-reverb',
          ambienceId: 'rain',
          secondAmbienceId: null,
        }),
      );

      // Na aba Playlists, faixa com videoId envia o videoId + efeito ativo
      act(() => {
        scope.__SLOWCORE_SET_LOCAL_SCREEN__?.('playlists');
      });
      await user.click(screen.getByRole('button', { name: /^Favoritas/i }));
      await user.click(screen.getByRole('button', { name: 'Mais ações de Brisa Sintética' }));
      await user.click(screen.getByRole('button', { name: 'Abrir rádio de Brisa Sintética' }));

      expect(openTrackRadio).toHaveBeenLastCalledWith(
        JSON.stringify({
          videoId: 'sintetico11',
          title: 'Brisa Sintética',
          author: 'Canal Demo',
          presetId: 'slowed-reverb',
          ambienceId: 'rain',
          secondAmbienceId: null,
        }),
      );
    } finally {
      delete scope.SlowCoreAndroid;
    }
  });

  it('conta reprodução local após 30 s ativos ao tocar faixa da playlist e ignora arquivo avulso', async () => {
    const tracks = [
      {
        id: 'yt-hist-1',
        title: 'Sinal Calmo',
        author: 'Canal Demo',
        durationSeconds: 180,
        sourceUrl: 'https://www.youtube.com/watch?v=hist0000011',
        videoId: 'hist0000011',
        fileName: 'yt_hist.opus',
        mimeType: 'audio/ogg',
        sizeBytes: 1_500_000,
        addedAtMs: 1_000,
        audioUrl: 'https://appassets.androidplatform.net/playlist/yt_hist.opus',
        thumbnailUrl: '',
        audioBitrateKbps: 160,
      },
    ];
    const playlists = [
      {
        id: 'favorites',
        name: 'Favoritas',
        color: '#EC4899',
        isFavorites: true,
        effect: null,
        trackIds: ['yt-hist-1'],
      },
    ];
    const recordTrackPlay = vi.fn(() => true);
    const scope = globalThis as unknown as {
      __SLOWCORE_SET_LOCAL_SCREEN__?: (screen: string) => void;
      SlowCoreAndroid?: {
        getLocalScreen?: () => string;
        getPlaylistsJson?: () => string;
        getPersonalPlaylistJson?: () => string;
        getYoutubeDownloadStatusJson?: () => string;
        recordTrackPlay?: (trackId: string) => boolean;
        switchTab?: (tab: string) => void;
      };
    };

    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        blob: async () => new Blob(['audio'], { type: 'audio/ogg' }),
      })),
    );

    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'studio',
      getPlaylistsJson: () => JSON.stringify(playlists),
      getPersonalPlaylistJson: () => JSON.stringify(tracks),
      getYoutubeDownloadStatusJson: () => '',
      recordTrackPlay,
      switchTab: vi.fn(),
    };

    try {
      const user = userEvent.setup();
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      // Arquivo solto (sem trackId) tocando 30 s não registra histórico
      fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
        target: {
          files: [new File(['a'], 'avulsa-local.wav', { type: 'audio/wav' })],
        },
      });
      await screen.findByRole('heading', { name: 'avulsa-local.wav' });
      await user.click(screen.getByRole('button', { name: /^Tocar$/i }));
      for (let t = 3; t <= 33; t += 3) {
        act(() => {
          mockPlayer.seek(t);
        });
      }
      expect(recordTrackPlay).not.toHaveBeenCalled();

      // Carrega faixa da playlist e acumula 30 s em passos normais (<= 5 s)
      act(() => {
        scope.__SLOWCORE_SET_LOCAL_SCREEN__?.('playlists');
      });
      await user.click(screen.getByRole('button', { name: /^Favoritas/i }));
      await user.click(screen.getByRole('button', { name: 'Tocar' }));

      await waitFor(() => {
        expect(screen.getByLabelText('Tocador em execução')).toBeInTheDocument();
      });

      for (let t = 3; t <= 27; t += 3) {
        act(() => {
          mockPlayer.seek(t);
        });
      }
      expect(recordTrackPlay).not.toHaveBeenCalled();

      act(() => {
        mockPlayer.seek(30);
      });
      expect(recordTrackPlay).toHaveBeenCalledTimes(1);
      expect(recordTrackPlay).toHaveBeenCalledWith('yt-hist-1');

      act(() => {
        mockPlayer.seek(33);
      });
      expect(recordTrackPlay).toHaveBeenCalledTimes(1);
    } finally {
      delete scope.SlowCoreAndroid;
    }
  });

  it('abre lançamento de canal no YouTube Music mantendo efeito e ambientes ativos (Etapa 13.3)', async () => {
    const nowMs = 1_760_000_000_000;
    const tracks = [
      {
        id: 'yt-chan-1',
        title: 'Faixa Base Canal',
        author: 'Canal Base',
        durationSeconds: 180,
        sourceUrl: 'https://www.youtube.com/watch?v=base0000011',
        videoId: 'base0000011',
        fileName: 'yt_base.opus',
        mimeType: 'audio/ogg',
        sizeBytes: 1_500_000,
        addedAtMs: 1_000,
        audioUrl: 'https://appassets.androidplatform.net/playlist/yt_base.opus',
        thumbnailUrl: '',
        audioBitrateKbps: 160,
        channelId: 'UC_aEa8K-EOJ3D6gOs7HcyNg',
      },
    ];
    const openReleaseVideo = vi.fn(() => true);
    const scope = globalThis as unknown as {
      __SLOWCORE_SET_LOCAL_SCREEN__?: (screen: string) => void;
      SlowCoreAndroid?: {
        getLocalScreen?: () => string;
        getPlaylistsJson?: () => string;
        getPersonalPlaylistJson?: () => string;
        getYoutubeDownloadStatusJson?: () => string;
        getListenAgainJson?: () => string;
        getChannelReleasesJson?: () => string;
        refreshChannelReleases?: (force: boolean) => boolean;
        openReleaseVideo?: (payloadJson: string) => boolean;
        switchTab?: (tab: string) => void;
      };
    };

    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'studio',
      getPlaylistsJson: () => '[]',
      getPersonalPlaylistJson: () => JSON.stringify(tracks),
      getYoutubeDownloadStatusJson: () => '',
      getListenAgainJson: () =>
        JSON.stringify({ updatedAtMs: nowMs, staleDays: 14, totalHistoryCount: 0, tracks: [] }),
      getChannelReleasesJson: () =>
        JSON.stringify({
          updatedAtMs: nowMs,
          refreshIntervalHours: 12,
          channelCount: 1,
          refreshing: false,
          items: [
            {
              videoId: 'rel99999999',
              title: 'Estreia Sintética',
              channelId: 'UC_aEa8K-EOJ3D6gOs7HcyNg',
              channelName: 'Canal Base',
              publishedAtMs: nowMs,
              thumbnailUrl: 'https://i.ytimg.com/vi/rel99999999/hqdefault.jpg',
            },
          ],
        }),
      refreshChannelReleases: vi.fn(() => false),
      openReleaseVideo,
      switchTab: vi.fn(),
    };

    try {
      const user = userEvent.setup();
      const { adapter } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      // Mistura Chuva no Slowed + Reverb antes de ir para Playlists -> Lançamentos
      await user.click(screen.getByRole('button', { name: 'Chuva' }));
      act(() => {
        scope.__SLOWCORE_SET_LOCAL_SCREEN__?.('playlists');
      });

      await user.click(screen.getByRole('button', { name: 'Descobrir' }));
      await user.click(screen.getByRole('button', { name: 'Abrir lançamento Estreia Sintética' }));

      expect(openReleaseVideo).toHaveBeenCalledWith(
        JSON.stringify({
          videoId: 'rel99999999',
          presetId: 'slowed-reverb',
          ambienceId: 'rain',
          secondAmbienceId: null,
        }),
      );
    } finally {
      delete scope.SlowCoreAndroid;
    }
  });

  it('abre faixa de uma rádio guardada no YouTube Music mantendo efeito e ambientes ativos (Etapa 13.4)', async () => {
    const nowMs = 1_760_000_000_000;
    const openSavedRadioTrack = vi.fn(() => true);
    const scope = globalThis as unknown as {
      __SLOWCORE_SET_LOCAL_SCREEN__?: (screen: string) => void;
      SlowCoreAndroid?: {
        getLocalScreen?: () => string;
        getPlaylistsJson?: () => string;
        getPersonalPlaylistJson?: () => string;
        getYoutubeDownloadStatusJson?: () => string;
        getSavedRadiosJson?: () => string;
        openSavedRadioTrack?: (payloadJson: string) => boolean;
        switchTab?: (tab: string) => void;
      };
    };

    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'studio',
      getPlaylistsJson: () => '[]',
      getPersonalPlaylistJson: () => '[]',
      getYoutubeDownloadStatusJson: () => '',
      getSavedRadiosJson: () =>
        JSON.stringify([
          {
            id: 'radio-save-1',
            name: 'Rádio · Madrugada',
            sourceUrl: 'https://music.youtube.com/watch?v=save0000001',
            savedAtMs: nowMs,
            tracks: [
              {
                title: 'Eco Sintético',
                artist: 'Canal Demo',
                videoId: 'save0000002',
                thumbnailUrl: 'https://i.ytimg.com/vi/save0000002/hqdefault.jpg',
                alreadyDownloaded: false,
              },
            ],
          },
        ]),
      openSavedRadioTrack,
      switchTab: vi.fn(),
    };

    try {
      const user = userEvent.setup();
      const { adapter } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      await user.click(screen.getByRole('button', { name: 'Chuva' }));
      act(() => {
        scope.__SLOWCORE_SET_LOCAL_SCREEN__?.('playlists');
      });

      await user.click(screen.getByRole('button', { name: 'Descobrir' }));
      await user.click(screen.getByRole('button', { name: 'Abrir da rádio Eco Sintético' }));

      expect(openSavedRadioTrack).toHaveBeenCalledWith(
        JSON.stringify({
          videoId: 'save0000002',
          title: 'Eco Sintético',
          artist: 'Canal Demo',
          presetId: 'slowed-reverb',
          ambienceId: 'rain',
          secondAmbienceId: null,
        }),
      );
    } finally {
      delete scope.SlowCoreAndroid;
    }
  });

  it('pré-carrega a próxima faixa ~30 s antes do fim, descarta se mudar a fila e controla transição suave (Etapa 14.1)', async () => {
    const user = userEvent.setup();
    localStorage.removeItem('slowcore:crossfade:v1');
    const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    const f1 = new File(['a'], 'faixa-1.wav', { type: 'audio/wav' });
    const f2 = new File(['b'], 'faixa-2.wav', { type: 'audio/wav' });
    const f3 = new File(['c'], 'faixa-3.wav', { type: 'audio/wav' });
    fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
      target: { files: [f1, f2, f3] },
    });

    await screen.findByRole('heading', { name: 'faixa-1.wav' });
    expect(adapter.decodeAudioFile).toHaveBeenCalledTimes(1);

    // Transição suave começa desligada; ao ligar mostra slider 2–12 s
    const crossfadeBtn = screen.getByRole('button', { name: 'Desligada' });
    expect(crossfadeBtn).toHaveAttribute('aria-pressed', 'false');
    await user.click(crossfadeBtn);
    const slider = screen.getByLabelText('Duração da transição suave');
    fireEvent.change(slider, { target: { value: '6' } });
    expect(mockPlayer.setCrossfade).toHaveBeenLastCalledWith({
      enabled: true,
      durationSeconds: 6,
    });

    // Inicia e entra nos últimos 30 s da faixa-1 -> pré-carrega faixa-2
    await user.click(screen.getByRole('button', { name: /^Tocar$/i }));
    act(() => {
      mockPlayer.seek(155);
    });
    await waitFor(() => {
      expect(mockPlayer.prepareNext).toHaveBeenCalledWith(
        expect.objectContaining({ buffer: expect.any(Object) }),
      );
    });
    expect(adapter.decodeAudioFile).toHaveBeenCalledTimes(2);

    // Ao remover a faixa-2 preparada, descarta a preparação e passa a preparar a nova próxima (faixa-3)
    mockPlayer.prepareNext.mockClear();
    await user.click(screen.getByRole('button', { name: 'Organizar' }));
    await user.click(screen.getByRole('button', { name: 'Remover faixa 2 da fila' }));
    expect(mockPlayer.prepareNext).toHaveBeenCalledWith(null);

    await waitFor(() => {
      expect(mockPlayer.getPreparedNextId()).toBeTruthy();
    });

    // Ao chegar ao fim, promove faixa-3 direto sem chamar loadBuffer novamente
    mockPlayer.loadBuffer.mockClear();
    const decodeCountBeforeTransition = (adapter.decodeAudioFile as ReturnType<typeof vi.fn>).mock
      .calls.length;
    act(() => {
      mockPlayer.finishTrack();
    });
    await screen.findByRole('heading', { name: 'faixa-3.wav' });
    expect(mockPlayer.loadBuffer).not.toHaveBeenCalled();
    expect(adapter.decodeAudioFile).toHaveBeenCalledTimes(decodeCountBeforeTransition);
  });

  it('Mesmo volume começa ligado com ajuste -14 LUFS e pode ser desligado sem pausar (Etapa 14.2)', async () => {
    const user = userEvent.setup();
    localStorage.removeItem('slowcore:loudness-norm:v1');
    const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
    render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

    fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
      target: {
        files: [new File(['a'], 'norm-demo.wav', { type: 'audio/wav' })],
      },
    });
    await screen.findByRole('heading', { name: 'norm-demo.wav' });

    const normBtn = screen.getByRole('button', { name: 'Mesmo volume em todas' });
    expect(normBtn).toHaveAttribute('aria-pressed', 'true');
    expect(mockPlayer.setLoudnessNormalization).toHaveBeenCalledWith(true);
    expect(mockPlayer.loadBuffer).toHaveBeenLastCalledWith(
      expect.any(Object),
      expect.any(Number),
      expect.any(Number),
    );

    await user.click(screen.getByRole('button', { name: /^Tocar$/i }));
    await user.click(normBtn);

    expect(normBtn).toHaveAttribute('aria-pressed', 'false');
    expect(normBtn).toHaveTextContent('Mesmo volume: Desligado');
    expect(mockPlayer.setLoudnessNormalization).toHaveBeenLastCalledWith(false);
    expect(mockPlayer.pause).not.toHaveBeenCalled();
  });

  it('restaura fila, faixa, posição pausada, aleatório, repetição e efeito na tela Playlists (Etapa 14.3)', async () => {
    const tracks = [
      {
        id: 'trk-a',
        title: 'Horizonte Calmo',
        author: 'Canal Demo A',
        durationSeconds: 180,
        sourceUrl: 'https://www.youtube.com/watch?v=horizonte01',
        videoId: 'horizonte01',
        fileName: 'trk_a.m4a',
        mimeType: 'audio/mp4',
        sizeBytes: 1_200_000,
        addedAtMs: 1_000,
        audioUrl: 'https://appassets.androidplatform.net/playlist/trk_a.m4a',
        thumbnailUrl: '',
        audioBitrateKbps: 160,
      },
      {
        id: 'trk-b',
        title: 'Vento Suave',
        author: 'Canal Demo B',
        durationSeconds: 180,
        sourceUrl: 'https://www.youtube.com/watch?v=ventosuave1',
        videoId: 'ventosuave1',
        fileName: 'trk_b.m4a',
        mimeType: 'audio/mp4',
        sizeBytes: 1_300_000,
        addedAtMs: 2_000,
        audioUrl: 'https://appassets.androidplatform.net/playlist/trk_b.m4a',
        thumbnailUrl: '',
        audioBitrateKbps: 160,
      },
    ];
    const savedSnapshot = {
      version: 1,
      queueTrackIds: ['trk-b', 'trk-a'],
      currentTrackId: 'trk-b',
      currentIndex: 0,
      positionSeconds: 73.4,
      shuffled: true,
      originalOrderTrackIds: ['trk-a', 'trk-b'],
      repeatTrack: true,
      effect: {
        mode: 'auto',
        selectedAutoPreset: 'nightcore',
        autoAmbienceId: 'rain',
        autoSecondAmbienceId: null,
        manualSettings: getPresetById('nightcore').settings,
        activeCustomPresetId: null,
      },
      savedAtMs: 1_760_000_000_000,
    };

    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        status: 200,
        blob: async () => new Blob(['audio-data'], { type: 'audio/mp4' }),
      })),
    );
    const savePlaybackResumeJson = vi.fn((_json: string) => true);
    const clearPlaybackResume = vi.fn(() => true);
    const scope = globalThis as unknown as {
      SlowCoreAndroid?: Record<string, unknown>;
    };
    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'playlists',
      getPlaylistsJson: () => '[]',
      getPersonalPlaylistJson: () => JSON.stringify(tracks),
      getYoutubeDownloadStatusJson: () => '',
      loadPlaybackResumeJson: () => JSON.stringify(savedSnapshot),
      savePlaybackResumeJson,
      clearPlaybackResume,
      switchTab: vi.fn(),
    };

    try {
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      await waitFor(() => {
        const mini = screen.getByLabelText('Tocador em execução');
        expect(within(mini).getByText('Vento Suave')).toBeInTheDocument();
        expect(within(mini).getByText(/Nightcore \+ Chuva/i)).toBeInTheDocument();
      });

      expect(mockPlayer.seek).toHaveBeenCalledWith(73.4);
      expect(mockPlayer.play).not.toHaveBeenCalled();
      expect(mockPlayer.setLoop).toHaveBeenCalledWith(
        expect.objectContaining({ repeatTrack: true }),
      );
      const miniRestore = screen.getByLabelText('Tocador em execução');
      await userEvent.setup().click(
        within(miniRestore).getByRole('button', { name: 'Mais ações do tocador' }),
      );
      expect(screen.getByRole('button', { name: 'Desativar aleatório' })).toHaveAttribute(
        'aria-pressed',
        'true',
      );
    } finally {
      vi.unstubAllGlobals();
      delete scope.SlowCoreAndroid;
    }
  });

  it('restaura próxima faixa sobrevivente em 0 s se a faixa ativa foi apagada e limpa retrato ao abrir arquivo avulso (Etapa 14.3)', async () => {
    const survivingTrack = {
      id: 'trk-2',
      title: 'Sobrevivente',
      author: 'Canal Demo',
      durationSeconds: 180,
      sourceUrl: 'https://www.youtube.com/watch?v=sobrevive01',
      videoId: 'sobrevive01',
      fileName: 'trk_2.m4a',
      mimeType: 'audio/mp4',
      sizeBytes: 1_100_000,
      addedAtMs: 2_000,
      audioUrl: 'https://appassets.androidplatform.net/playlist/trk_2.m4a',
      thumbnailUrl: '',
      audioBitrateKbps: 160,
    };
    const staleSnapshot = {
      version: 1,
      queueTrackIds: ['trk-apagada', 'trk-2'],
      currentTrackId: 'trk-apagada',
      currentIndex: 0,
      positionSeconds: 88,
      shuffled: false,
      repeatTrack: false,
      effect: {
        mode: 'auto',
        selectedAutoPreset: 'slowed-reverb',
        autoAmbienceId: null,
        autoSecondAmbienceId: null,
        manualSettings: getPresetById('slowed-reverb').settings,
        activeCustomPresetId: null,
      },
      savedAtMs: 1_760_000_000_000,
    };

    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        status: 200,
        blob: async () => new Blob(['audio-data'], { type: 'audio/mp4' }),
      })),
    );
    const savePlaybackResumeJson = vi.fn((_json: string) => true);
    const clearPlaybackResume = vi.fn(() => true);
    const scope = globalThis as unknown as {
      SlowCoreAndroid?: Record<string, unknown>;
    };
    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'studio',
      getPlaylistsJson: () => '[]',
      getPersonalPlaylistJson: () => JSON.stringify([survivingTrack]),
      getYoutubeDownloadStatusJson: () => '',
      loadPlaybackResumeJson: () => JSON.stringify(staleSnapshot),
      savePlaybackResumeJson,
      clearPlaybackResume,
      switchTab: vi.fn(),
    };

    try {
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      await screen.findByRole('heading', { name: 'Sobrevivente.m4a' });
      expect(mockPlayer.play).not.toHaveBeenCalled();
      expect(mockPlayer.seek).not.toHaveBeenCalled();
      expect(savePlaybackResumeJson).toHaveBeenCalled();
      const updatedPayload = JSON.parse(
        (savePlaybackResumeJson.mock.calls.at(-1)?.[0] as string) ?? '{}',
      );
      expect(updatedPayload.currentTrackId).toBe('trk-2');
      expect(updatedPayload.positionSeconds).toBe(0);

      // Abrir arquivo avulso limpa o retrato anterior e não grava o arquivo avulso
      const saveCallsBeforeLoose = savePlaybackResumeJson.mock.calls.length;
      fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
        target: {
          files: [new File(['local'], 'avulsa-cel.wav', { type: 'audio/wav' })],
        },
      });
      await screen.findByRole('heading', { name: 'avulsa-cel.wav' });
      expect(clearPlaybackResume).toHaveBeenCalledTimes(1);
      expect(savePlaybackResumeJson.mock.calls.length).toBe(saveCallsBeforeLoose);
    } finally {
      vi.unstubAllGlobals();
      delete scope.SlowCoreAndroid;
    }
  });

  it('salva retrato a cada 5 s tocando, ao pausar e ao sair do app (Etapa 14.3)', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval', 'Date'] });
    const tracks = [
      {
        id: 'trk-save',
        title: 'Sessão Contínua',
        author: 'Canal Demo',
        durationSeconds: 180,
        sourceUrl: 'https://www.youtube.com/watch?v=sessaocont1',
        videoId: 'sessaocont1',
        fileName: 'trk_save.m4a',
        mimeType: 'audio/mp4',
        sizeBytes: 1_100_000,
        addedAtMs: 1_000,
        audioUrl: 'https://appassets.androidplatform.net/playlist/trk_save.m4a',
        thumbnailUrl: '',
        audioBitrateKbps: 160,
      },
    ];
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        status: 200,
        blob: async () => new Blob(['audio-data'], { type: 'audio/mp4' }),
      })),
    );
    const savePlaybackResumeJson = vi.fn((_json: string) => true);
    const scope = globalThis as unknown as {
      SlowCoreAndroid?: Record<string, unknown>;
      __SLOWCORE_FLUSH_RESUME__?: () => void;
    };
    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'playlists',
      getPlaylistsJson: () => '[]',
      getPersonalPlaylistJson: () => JSON.stringify(tracks),
      getYoutubeDownloadStatusJson: () => '',
      loadPlaybackResumeJson: () => '',
      savePlaybackResumeJson,
      clearPlaybackResume: vi.fn(() => true),
      switchTab: vi.fn(),
    };

    try {
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      fireEvent.click(await screen.findByRole('button', { name: 'Tocar Todas as músicas' }));

      await waitFor(() => {
        expect(mockPlayer.loadBuffer).toHaveBeenCalled();
        expect(savePlaybackResumeJson).toHaveBeenCalled();
      });

      // Inicia reprodução, avança posição e dispara janela periódica de 5 s
      savePlaybackResumeJson.mockClear();
      await act(async () => {
        await mockPlayer.play();
      });
      act(() => {
        mockPlayer.seek(35);
      });
      // `seek` pausa no mock -> retoma reprodução em 35 s
      await act(async () => {
        await mockPlayer.play();
      });
      act(() => {
        vi.advanceTimersByTime(5_100);
      });
      expect(savePlaybackResumeJson).toHaveBeenCalled();
      expect(
        JSON.parse((savePlaybackResumeJson.mock.calls.at(-1)?.[0] as string) ?? '{}')
          .positionSeconds,
      ).toBe(35);

      // Pausar e sair também garantem gravação imediata
      savePlaybackResumeJson.mockClear();
      act(() => {
        mockPlayer.pause();
      });
      expect(savePlaybackResumeJson).toHaveBeenCalledTimes(1);

      act(() => {
        scope.__SLOWCORE_FLUSH_RESUME__?.();
      });
      expect(savePlaybackResumeJson).toHaveBeenCalledTimes(2);
    } finally {
      vi.useRealTimers();
      vi.unstubAllGlobals();
      delete scope.SlowCoreAndroid;
    }
  });

  it('ativa Timer para dormir (15 min, personalizado e Fim desta música), despacha fade e pausa sem avançar fila (Etapa 14.4)', async () => {
    const user = userEvent.setup();
    let activeSleepJson = '';
    const startSleepTimerMinutes = vi.fn((mins: number) => {
      activeSleepJson = JSON.stringify({
        mode: 'duration',
        active: true,
        remainingMs: mins * 60_000,
        totalDurationMs: mins * 60_000,
        fadeStarted: false,
      });
      return true;
    });
    const startSleepTimerEndOfTrack = vi.fn(() => {
      activeSleepJson = JSON.stringify({
        mode: 'end-of-track',
        active: true,
        remainingMs: 0,
        totalDurationMs: 0,
        fadeStarted: false,
      });
      return true;
    });
    const cancelSleepTimer = vi.fn(() => {
      activeSleepJson = '';
      return true;
    });
    const notifyTrackEnded = vi.fn(() => {
      activeSleepJson = '';
      scope.__SLOWCORE_SLEEP_TIMER_UPDATED__?.();
      return true;
    });

    const scope = globalThis as unknown as {
      SlowCoreAndroid?: Record<string, unknown>;
      __SLOWCORE_ANDROID_CONTROL__?: {
        sleepStop?: (fadeSeconds?: number) => boolean;
        sleepCancel?: () => boolean;
      };
      __SLOWCORE_SLEEP_TIMER_UPDATED__?: () => void;
    };
    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'studio',
      getPlaylistsJson: () => '[]',
      getPersonalPlaylistJson: () => '[]',
      getYoutubeDownloadStatusJson: () => '',
      getSleepTimerJson: () => activeSleepJson,
      startSleepTimerMinutes,
      startSleepTimerEndOfTrack,
      cancelSleepTimer,
      notifyTrackEnded,
      switchTab: vi.fn(),
    };

    try {
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
        target: {
          files: [
            new File(['a'], 'faixa-sono-1.wav', { type: 'audio/wav' }),
            new File(['b'], 'faixa-sono-2.wav', { type: 'audio/wav' }),
          ],
        },
      });
      await screen.findByRole('heading', { name: 'faixa-sono-1.wav' });

      // Abre menu do timer e escolhe 15 min + outro tempo (25 min)
      await user.click(screen.getByRole('button', { name: 'Timer para dormir' }));
      await user.click(screen.getByRole('button', { name: '15 min' }));
      expect(startSleepTimerMinutes).toHaveBeenCalledWith(15);
      expect(screen.getByText(/Dormir: 15:00/i)).toBeInTheDocument();

      const customInput = screen.getByLabelText('Outro tempo em minutos');
      await user.type(customInput, '25');
      await user.click(screen.getByRole('button', { name: 'Iniciar' }));
      expect(startSleepTimerMinutes).toHaveBeenCalledWith(25);

      // Comandos nativos sleepStop / sleepCancel chegam ao tocador
      act(() => {
        scope.__SLOWCORE_ANDROID_CONTROL__?.sleepStop?.(20);
      });
      expect(mockPlayer.sleepStop).toHaveBeenCalledWith(20);
      act(() => {
        scope.__SLOWCORE_ANDROID_CONTROL__?.sleepCancel?.();
      });
      expect(mockPlayer.cancelSleepFade).toHaveBeenCalled();

      // Desligar cancela no serviço nativo
      await user.click(screen.getByRole('button', { name: 'Desligar' }));
      expect(cancelSleepTimer).toHaveBeenCalled();
      expect(
        within(screen.getByLabelText('Configurar timer para dormir')).getByText('Desligado'),
      ).toBeInTheDocument();

      // Liga "Fim desta música", limpa preparação da próxima e pausa no fim sem avançar fila
      await user.click(screen.getByRole('button', { name: 'Fim desta música' }));
      expect(startSleepTimerEndOfTrack).toHaveBeenCalled();
      await user.click(screen.getByRole('button', { name: /^Tocar$/i }));
      mockPlayer.pause.mockClear();
      act(() => {
        mockPlayer.finishTrack();
      });
      expect(mockPlayer.pause).toHaveBeenCalled();
      expect(notifyTrackEnded).toHaveBeenCalled();
      expect(screen.getByRole('heading', { name: 'faixa-sono-1.wav' })).toBeInTheDocument();
    } finally {
      delete scope.SlowCoreAndroid;
    }
  });

  it(
    'exibe Letra sincronizada com busca plugável, clique para pular, ajuste de atraso, alternativas, edição offline e opções (Etapa 14.5)',
    async () => {
    const user = userEvent.setup();
    const savedLyricsMap = new Map<string, string>();
    let settingsJson = JSON.stringify({
      autoFetchOnDownload: false,
      providerBaseUrl: 'https://lrclib.net',
    });

    const scope = globalThis as unknown as {
      SlowCoreAndroid?: Record<string, unknown>;
      __SLOWCORE_LYRICS_SEARCH_RESULT__?: (reqId: string, resultJson: string) => void;
    };

    const requestLyricsSearch = vi.fn((requestId: string) => {
      const payload = JSON.stringify({
        ok: true,
        candidates: [
          {
            id: 'cand-1',
            trackName: 'Melodia Sintética',
            artistName: 'Banda Fictícia',
            durationSeconds: 180,
            syncedLyrics:
              '[00:05.00]Verso inventado um\n[00:15.00]Refrão fictício dois\n[00:30.00]Fecho imaginário três',
            plainLyrics: 'Verso inventado um',
            source: 'lrclib',
          },
          {
            id: 'cand-2',
            trackName: 'Melodia Sintética (Alternativa)',
            artistName: 'Banda Fictícia',
            durationSeconds: 180,
            syncedLyrics: '[00:08.00]Outra versão inventada',
            plainLyrics: null,
            source: 'lrclib',
          },
        ],
      });
      setTimeout(() => {
        scope.__SLOWCORE_LYRICS_SEARCH_RESULT__?.(requestId, payload);
      }, 0);
      return true;
    });

    const saveLyricsJson = vi.fn((key: string, json: string) => {
      savedLyricsMap.set(key, json);
      return true;
    });
    const setLyricsSettingsJson = vi.fn((json: string) => {
      settingsJson = json;
      return true;
    });

    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'studio',
      getPlaylistsJson: () => '[]',
      getPersonalPlaylistJson: () => '[]',
      getYoutubeDownloadStatusJson: () => '',
      loadLyricsJson: (key: string) => savedLyricsMap.get(key) ?? '',
      saveLyricsJson,
      deleteLyrics: (key: string) => savedLyricsMap.delete(key),
      getLyricsSettingsJson: () => settingsJson,
      setLyricsSettingsJson,
      requestLyricsSearch,
      switchTab: vi.fn(),
    };

    try {
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
        target: {
          files: [
            new File(
              ['a'],
              'Banda Fictícia - Melodia Sintética (Official Video).wav',
              { type: 'audio/wav' },
            ),
          ],
        },
      });
      await screen.findByRole('heading', {
        name: 'Banda Fictícia - Melodia Sintética (Official Video).wav',
      });

      await user.click(screen.getByRole('button', { name: 'Letra' }));

      await waitFor(() => {
        expect(screen.getByRole('button', { name: 'Verso inventado um' })).toBeInTheDocument();
      });
      expect(requestLyricsSearch).toHaveBeenCalledWith(
        expect.any(String),
        'Melodia Sintética',
        'Banda Fictícia',
      );
      expect(saveLyricsJson).toHaveBeenCalled();

      // Acompanha posição atual e tocar na linha leva até ela
      act(() => {
        mockPlayer.seek(16);
      });
      await waitFor(() => {
        expect(screen.getByRole('button', { name: 'Refrão fictício dois' })).toHaveAttribute(
          'aria-current',
          'true',
        );
      });

      mockPlayer.seek.mockClear();
      await user.click(screen.getByRole('button', { name: 'Fecho imaginário três' }));
      expect(mockPlayer.seek).toHaveBeenCalledWith(30);

      // Adiantar / atrasar persiste no aparelho
      await user.click(screen.getByRole('button', { name: 'Atrasar (+0,5 s)' }));
      expect(screen.getByRole('button', { name: /\+0\.5 s · Zerar/i })).toBeInTheDocument();

      // Troca candidato com "Não é esta"
      await user.click(screen.getByRole('button', { name: 'Não é esta' }));
      await user.click(
        screen.getByRole('button', { name: /Melodia Sintética \(Alternativa\)/i }),
      );
      expect(screen.getByRole('button', { name: 'Outra versão inventada' })).toBeInTheDocument();

      // Edição manual salva offline e Opções começa com busca ao baixar desligada
      await user.click(screen.getByRole('button', { name: 'Colar / editar' }));
      const editor = screen.getByLabelText('Texto da letra para salvar offline');
      fireEvent.change(editor, { target: { value: '[00:02.00]Letra editada à mão' } });
      await user.click(screen.getByRole('button', { name: 'Salvar no aparelho' }));
      expect(screen.getByRole('button', { name: 'Letra editada à mão' })).toBeInTheDocument();

      await user.click(screen.getByRole('button', { name: 'Opções de letra' }));
      const autoCheck = screen.getByLabelText(/Buscar letra automaticamente ao baixar/i);
      expect(autoCheck).not.toBeChecked();
      await user.click(autoCheck);
      expect(setLyricsSettingsJson).toHaveBeenCalledWith(
        expect.stringContaining('"autoFetchOnDownload":true'),
      );
    } finally {
      delete scope.SlowCoreAndroid;
    }
  },
    15_000,
  );

  it(
    'Etapa 14.5: limpa ft./feat., prioriza artista do título e faz fallback sem artista quando canal difere',
    async () => {
    const user = userEvent.setup();
    const savedLyricsMap = new Map<string, string>();
    const scope = window as unknown as {
      SlowCoreAndroid?: Record<string, unknown>;
      __SLOWCORE_LYRICS_SEARCH_RESULT__?: (reqId: string, resultJson: string) => void;
    };

    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        blob: async () => new Blob(['audio'], { type: 'audio/ogg' }),
      })),
    );

    const requestLyricsSearch = vi.fn(
      (requestId: string, _title: string, artist: string) => {
        const payload =
          artist.trim().length > 0
            ? JSON.stringify({ ok: true, candidates: [] })
            : JSON.stringify({
                ok: true,
                candidates: [
                  {
                    id: 'cand-fb-1',
                    trackName: 'Brisa Inventada',
                    artistName: 'Cantor Exemplo',
                    durationSeconds: 180,
                    syncedLyrics: '[00:05.00]Verso fallback sintético',
                    plainLyrics: 'Verso fallback sintético',
                    source: 'lrclib',
                  },
                ],
              });
        setTimeout(() => {
          scope.__SLOWCORE_LYRICS_SEARCH_RESULT__?.(requestId, payload);
        }, 0);
        return true;
      },
    );

    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'playlists',
      getPlaylistsJson: () => '[]',
      getPersonalPlaylistJson: () =>
        JSON.stringify([
          {
            id: 'trk-fb-1',
            title: 'Cantor Exemplo - Brisa Inventada ft. Convidado (Official Music Video)',
            author: 'Canal Reup Exemplo - Topic',
            durationSeconds: 180,
            sourceUrl: 'https://www.youtube.com/watch?v=fb1',
            videoId: 'fb1',
            fileName: 'yt_fb1.opus',
            mimeType: 'audio/ogg',
            sizeBytes: 1_500_000,
            addedAtMs: 1_000,
            audioUrl: 'https://appassets.androidplatform.net/playlist/yt_fb1.opus',
            thumbnailUrl: null,
          },
        ]),
      getYoutubeDownloadStatusJson: () => '',
      loadLyricsJson: (key: string) => savedLyricsMap.get(key) ?? '',
      saveLyricsJson: (key: string, json: string) => {
        savedLyricsMap.set(key, json);
        return true;
      },
      deleteLyrics: (key: string) => savedLyricsMap.delete(key),
      getLyricsSettingsJson: () => '',
      setLyricsSettingsJson: () => true,
      requestLyricsSearch,
      switchTab: vi.fn(),
    };

    try {
      const { adapter } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      await user.click(screen.getByRole('button', { name: /^Todas as músicas/i }));
      await user.click(screen.getByRole('button', { name: 'Tocar' }));
      await waitFor(() => {
        expect(screen.getByLabelText('Tocador em execução')).toBeInTheDocument();
      });
      await user.click(screen.getByRole('button', { name: /Abrir efeitos para Cantor Exemplo/i }));
      await user.click(screen.getByRole('button', { name: 'Letra' }));

      await waitFor(
        () => {
          expect(screen.getByRole('button', { name: 'Verso fallback sintético' })).toBeInTheDocument();
        },
        { timeout: 3500 },
      );

      expect(requestLyricsSearch).toHaveBeenNthCalledWith(
        1,
        expect.any(String),
        'Brisa Inventada',
        'Cantor Exemplo',
      );
      expect(requestLyricsSearch).toHaveBeenNthCalledWith(
        2,
        expect.any(String),
        'Brisa Inventada',
        '',
      );
    } finally {
      vi.unstubAllGlobals();
      delete scope.SlowCoreAndroid;
    }
  },
    15_000,
  );

  it('Etapa 14.6: envia segundos reais ouvidos e efeito ativo ao trocar de efeito e pausar sem duplicar', async () => {
    const user = userEvent.setup();
    const recordTrackPlay = vi.fn((_trackId: string) => true);
    const recordListeningJson = vi.fn((_payloadJson: string) => true);
    const scope = window as unknown as {
      SlowCoreAndroid?: Record<string, unknown>;
    };

    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        blob: async () => new Blob(['audio'], { type: 'audio/ogg' }),
      })),
    );

    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'playlists',
      getPlaylistsJson: () => '[]',
      getPersonalPlaylistJson: () =>
        JSON.stringify([
          {
            id: 'trk-recap-1',
            title: 'Banda Exemplo - Onda Fictícia',
            author: 'Banda Exemplo',
            durationSeconds: 180,
            sourceUrl: 'https://www.youtube.com/watch?v=recap1',
            videoId: 'recap1',
            fileName: 'yt_recap1.opus',
            mimeType: 'audio/ogg',
            sizeBytes: 1_500_000,
            addedAtMs: 1_000,
            audioUrl: 'https://appassets.androidplatform.net/playlist/yt_recap1.opus',
            thumbnailUrl: null,
          },
        ]),
      getYoutubeDownloadStatusJson: () => '',
      getMonthlyHistoryJson: () => JSON.stringify({ version: 1, startedAtMs: 0, buckets: [] }),
      recordTrackPlay,
      recordListeningJson,
      switchTab: vi.fn(),
    };

    try {
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      await user.click(screen.getByRole('button', { name: /^Todas as músicas/i }));
      await user.click(screen.getByRole('button', { name: 'Tocar' }));
      await waitFor(() => {
        expect(screen.getByLabelText('Tocador em execução')).toBeInTheDocument();
      });

      // Estúdio começa em Slowed + Reverb (~0.85x) -> simula ~15 s ouvidos + seek saltado
      act(() => {
        void mockPlayer.play();
        for (let t = 3; t <= 15; t += 3) {
          mockPlayer.seek(t);
        }
        // Seek para frente (+50 s) não pode inflar segundos ouvidos
        mockPlayer.seek(65);
      });

      // Abre o estúdio e troca o efeito para Nightcore -> força flush do efeito anterior
      await user.click(screen.getByRole('button', { name: /Abrir efeitos para Banda Exemplo/i }));
      await user.click(screen.getByRole('button', { name: /Nightcore/i }));

      act(() => {
        for (let t = 68; t <= 86; t += 3) {
          mockPlayer.seek(t);
        }
        mockPlayer.pause();
      });

      expect(recordTrackPlay).toHaveBeenCalledTimes(1);
      expect(recordListeningJson.mock.calls.length).toBeGreaterThanOrEqual(2);

      const events = recordListeningJson.mock.calls.map((c) => JSON.parse(c[0] as string) as {
        trackId: string;
        title: string;
        effectId: string;
        listenedSeconds: number;
      });
      expect(events.every((e) => e.trackId === 'trk-recap-1')).toBe(true);
      expect(events.some((e) => e.effectId.startsWith('slowed'))).toBe(true);
      expect(events.some((e) => e.effectId === 'nightcore')).toBe(true);
      const totalLogged = events.reduce((acc, e) => acc + e.listenedSeconds, 0);
      // 15 s + 18 s = ~33 s reais (muito abaixo de 83 s se tivesse somado o seek!)
      expect(totalLogged).toBeGreaterThanOrEqual(25);
      expect(totalLogged).toBeLessThanOrEqual(45);
    } finally {
      vi.unstubAllGlobals();
      delete scope.SlowCoreAndroid;
    }
  }, 15_000);

  it('Etapa P3.1: lê o arquivo uma única vez quando decodeAudioBuffer existe e extrai letra embutida', async () => {
    const user = userEvent.setup();
    const fakeBuffer = createFakeAudioBuffer(180);
    const mockPlayer = createMockPlayer();
    const decodeAudioFile = vi.fn(async () => fakeBuffer);
    const decodeAudioBuffer = vi.fn(async () => fakeBuffer);
    const adapter: LocalStudioAudioAdapter = {
      decodeAudioFile,
      decodeAudioBuffer,
      estimateBpm: vi.fn(() => ({ bpm: 118, confidence: 0.9 })),
      analyzeSpectral: vi.fn(() => null),
      extractWaveform: vi.fn(() => new Array<number>(100).fill(0.5)),
      exportWav: vi.fn(async () => ({
        wavBuffer: new ArrayBuffer(44),
        durationSeconds: 180,
        peakBeforeNormalization: 0.7,
        peakAfterNormalization: 0.89,
      })),
      downloadWav: vi.fn(),
      createPlayer: () => mockPlayer.controller,
    };

    const lyricsText = '[00:01.50]Verso único lido antes de decodificar';
    const payload = new TextEncoder().encode(lyricsText);
    const frameSize = 1 + 3 + 1 + payload.length;
    const totalTagSize = 10 + frameSize;
    const tagBytes = new Uint8Array(10 + totalTagSize);
    tagBytes.set([0x49, 0x44, 0x33, 0x03, 0x00, 0x00], 0);
    tagBytes[6] = (totalTagSize >> 21) & 0x7f;
    tagBytes[7] = (totalTagSize >> 14) & 0x7f;
    tagBytes[8] = (totalTagSize >> 7) & 0x7f;
    tagBytes[9] = totalTagSize & 0x7f;
    tagBytes.set([0x55, 0x53, 0x4c, 0x54], 10);
    tagBytes[14] = (frameSize >>> 24) & 0xff;
    tagBytes[15] = (frameSize >>> 16) & 0xff;
    tagBytes[16] = (frameSize >>> 8) & 0xff;
    tagBytes[17] = frameSize & 0xff;
    tagBytes[20] = 0x03;
    tagBytes.set([0x70, 0x6f, 0x72, 0x00], 21);
    tagBytes.set(payload, 25);

    const file = new File([tagBytes], 'faixa-unica.mp3', { type: 'audio/mpeg' });
    const arrayBufferSpy = vi.fn(async () => tagBytes.buffer);
    Object.defineProperty(file, 'arrayBuffer', {
      value: arrayBufferSpy,
      configurable: true,
    });

    const { container } = render(
      <LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />,
    );
    const input = container.querySelector(
      'input[aria-label="Selecionar arquivo de áudio local"]',
    ) as HTMLInputElement;
    await user.upload(input, file);

    await waitFor(() => {
      expect(mockPlayer.loadBuffer).toHaveBeenCalledTimes(1);
    });
    expect(arrayBufferSpy).toHaveBeenCalledTimes(1);
    expect(decodeAudioBuffer).toHaveBeenCalledTimes(1);
    expect(decodeAudioFile).not.toHaveBeenCalled();

    await user.click(screen.getByRole('button', { name: 'Letra' }));
    await waitFor(() => {
      expect(screen.getByText('Verso único lido antes de decodificar')).toBeInTheDocument();
    });
  });

  it('Etapa P3.1: rajada de Próxima aborta fetches obsoletos sem erro e aplica apenas a última faixa', async () => {
    const user = userEvent.setup();
    const scope = globalThis as unknown as {
      SlowCoreAndroid?: Record<string, unknown>;
      __SLOWCORE_ANDROID_CONTROL__?: { next?: () => boolean };
    };
    const fetchSignals: Array<{ url: string; signal?: AbortSignal; resolve: () => void }> = [];

    vi.stubGlobal(
      'fetch',
      vi.fn((url: string, init?: RequestInit) => {
        const signal = init?.signal ?? undefined;
        return new Promise((resolve, reject) => {
          const entry = {
            url,
            signal,
            resolve: () =>
              resolve({
                ok: true,
                blob: async () => new Blob(['audio'], { type: 'audio/ogg' }),
              }),
          };
          fetchSignals.push(entry);
          signal?.addEventListener(
            'abort',
            () => reject(new DOMException('Aborted', 'AbortError')),
            { once: true },
          );
        });
      }),
    );

    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'playlists',
      getPlaylistsJson: () => '[]',
      getPersonalPlaylistJson: () =>
        JSON.stringify(
          [1, 2, 3, 4].map((n) => ({
            id: `trk-burst-${n}`,
            title: `Faixa Teste ${n}`,
            author: 'Canal Teste',
            durationSeconds: 180,
            sourceUrl: `https://www.youtube.com/watch?v=burst${n}`,
            videoId: `burst${n}`,
            fileName: `yt_burst${n}.opus`,
            mimeType: 'audio/ogg',
            sizeBytes: 1_000_000,
            addedAtMs: n * 1000,
            audioUrl: `https://appassets.androidplatform.net/playlist/yt_burst${n}.opus`,
            thumbnailUrl: null,
          })),
        ),
      getYoutubeDownloadStatusJson: () => '',
      switchTab: vi.fn(),
    };

    try {
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      await user.click(screen.getByRole('button', { name: /^Todas as músicas/i }));
      await user.click(screen.getByRole('button', { name: 'Tocar' }));

      await waitFor(() => {
        expect(fetchSignals.length).toBe(1);
      });
      await act(async () => {
        fetchSignals[0]!.resolve();
      });
      await waitFor(() => {
        expect(mockPlayer.loadBuffer).toHaveBeenCalledTimes(1);
      });

      // Abre o Estúdio e dispara rajada rápida de 3 cliques "Próxima" via controle de mídia/fone
      await user.click(screen.getByRole('button', { name: /Abrir efeitos para Faixa Teste 1/i }));
      act(() => {
        expect(scope.__SLOWCORE_ANDROID_CONTROL__?.next?.()).toBe(true);
        expect(scope.__SLOWCORE_ANDROID_CONTROL__?.next?.()).toBe(true);
        expect(scope.__SLOWCORE_ANDROID_CONTROL__?.next?.()).toBe(true);
      });

      await waitFor(() => {
        expect(fetchSignals.length).toBe(4);
      });

      expect(fetchSignals[1]!.signal?.aborted).toBe(true);
      expect(fetchSignals[2]!.signal?.aborted).toBe(true);
      expect(fetchSignals[3]!.signal?.aborted).toBe(false);

      await act(async () => {
        fetchSignals[3]!.resolve();
      });

      await waitFor(() => {
        expect(
          screen.getByRole('heading', { level: 2, name: 'Faixa Teste 4.opus' }),
        ).toBeInTheDocument();
      });
      expect(mockPlayer.loadBuffer).toHaveBeenCalledTimes(2);
      expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    } finally {
      vi.unstubAllGlobals();
      delete scope.SlowCoreAndroid;
    }
  });

  it('Etapa P3.2: ticks de currentTime atualizam Waveform e Letra sem re-renderizar LocalStudioApp nem PlaylistsView', async () => {
    const user = userEvent.setup();
    const scope = globalThis as unknown as { SlowCoreAndroid?: Record<string, unknown> };
    const recordListeningJson = vi.fn();

    const lyricsText = '[00:02.00]Primeira linha isolada\n[00:10.00]Segunda linha isolada';
    const payload = new TextEncoder().encode(lyricsText);
    const frameSize = 1 + 3 + 1 + payload.length;
    const totalTagSize = 10 + frameSize;
    const tagBytes = new Uint8Array(10 + totalTagSize);
    tagBytes.set([0x49, 0x44, 0x33, 0x03, 0x00, 0x00], 0);
    tagBytes[6] = (totalTagSize >> 21) & 0x7f;
    tagBytes[7] = (totalTagSize >> 14) & 0x7f;
    tagBytes[8] = (totalTagSize >> 7) & 0x7f;
    tagBytes[9] = totalTagSize & 0x7f;
    tagBytes.set([0x55, 0x53, 0x4c, 0x54], 10);
    tagBytes[14] = (frameSize >>> 24) & 0xff;
    tagBytes[15] = (frameSize >>> 16) & 0xff;
    tagBytes[16] = (frameSize >>> 8) & 0xff;
    tagBytes[17] = frameSize & 0xff;
    tagBytes[20] = 0x03;
    tagBytes.set([0x70, 0x6f, 0x72, 0x00], 21);
    tagBytes.set(payload, 25);

    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        blob: async () => new Blob([tagBytes], { type: 'audio/mpeg' }),
      })),
    );

    let studioRenderReads = 0;
    scope.SlowCoreAndroid = {
      getLocalScreen: () => 'playlists',
      get getPlaylistsJson() {
        studioRenderReads += 1;
        return () => '[]';
      },
      getPersonalPlaylistJson: () =>
        JSON.stringify([
          {
            id: 'trk-p32-1',
            title: 'Banda Isolada - Pulso Limpo',
            author: 'Banda Isolada',
            durationSeconds: 180,
            sourceUrl: 'https://www.youtube.com/watch?v=p32',
            videoId: 'p32',
            fileName: 'yt_p32.mp3',
            mimeType: 'audio/mpeg',
            sizeBytes: 1_500_000,
            addedAtMs: 1_000,
            audioUrl: 'https://appassets.androidplatform.net/playlist/yt_p32.mp3',
            thumbnailUrl: null,
          },
        ]),
      getYoutubeDownloadStatusJson: () => '',
      getMonthlyHistoryJson: () => JSON.stringify({ version: 1, startedAtMs: 0, buckets: [] }),
      loadLyricsJson: () =>
        JSON.stringify({
          version: 1,
          trackKey: 'trk-p32-1',
          title: 'Banda Isolada - Pulso Limpo',
          artist: 'Banda Isolada',
          durationSeconds: 180,
          syncedLyrics: '[00:02.00]Primeira linha isolada\n[00:10.00]Segunda linha isolada',
          plainLyrics: null,
          source: 'cache',
          offsetSeconds: 0,
          useDurationRatio: false,
          savedAtMs: 1_000,
        }),
      recordListeningJson,
      switchTab: vi.fn(),
    };

    try {
      const { adapter, mockPlayer } = createMockAdapter({ detectedBpm: 120 });
      const rootRenders = vi.fn();

      render(
        <Profiler id="studio-root" onRender={rootRenders}>
          <LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />
        </Profiler>,
      );

      await user.click(screen.getByRole('button', { name: /^Todas as músicas/i }));
      await user.click(screen.getByRole('button', { name: 'Tocar' }));

      await waitFor(() => {
        expect(screen.getByLabelText('Tocador em execução')).toBeInTheDocument();
      });
      await act(async () => {
        await mockPlayer.play();
      });

      expect(mockPlayer.setHighFrequencyProgress).toHaveBeenLastCalledWith(false);

      // Em Playlists, 20 ticks contínuos não devem causar NENHUM render na árvore raiz,
      // enquanto o rastreador de escuta continua acumulando os segundos reais.
      rootRenders.mockClear();
      act(() => {
        for (let t = 2; t <= 40; t += 2) {
          mockPlayer.seek(t);
        }
      });
      expect(rootRenders).not.toHaveBeenCalled();
      expect(recordListeningJson.mock.calls.length).toBeGreaterThanOrEqual(2);

      // Vai para o Estúdio e abre a Letra: cadência sobe para true
      await user.click(screen.getByRole('button', { name: /Abrir efeitos para Banda Isolada/i }));
      await waitFor(() => {
        expect(mockPlayer.setHighFrequencyProgress).toHaveBeenLastCalledWith(true);
      });
      await user.click(screen.getByRole('button', { name: 'Letra' }));
      await waitFor(() => {
        expect(screen.getByText('Primeira linha isolada')).toBeInTheDocument();
      });

      // Ticks de progresso no Estúdio atualizam apenas Waveform e Letra (subárvores isoladas)
      // sem re-renderizar o componente raiz LocalStudioApp nem painéis irmãos.
      const readsBeforeTicks = studioRenderReads;
      act(() => {
        mockPlayer.seek(3);
      });
      const slider = screen.getByRole('slider', { name: 'Posição da música' });
      expect(slider).toHaveAttribute('aria-valuenow', '3');
      expect(screen.getByText('Primeira linha isolada').closest('button')).toHaveAttribute(
        'aria-current',
        'true',
      );

      act(() => {
        mockPlayer.seek(12);
      });
      expect(slider).toHaveAttribute('aria-valuenow', '12');
      expect(screen.getByText('Segunda linha isolada').closest('button')).toHaveAttribute(
        'aria-current',
        'true',
      );
      expect(studioRenderReads).toBe(readsBeforeTicks);
    } finally {
      vi.unstubAllGlobals();
      delete scope.SlowCoreAndroid;
    }
  });

  it('Etapa B3: focar campo digitável centraliza a tela para fugir do teclado, mas sliders não pulam', async () => {
    const originalScrollIntoView = HTMLElement.prototype.scrollIntoView;
    const scrollSpy = vi.fn();
    HTMLElement.prototype.scrollIntoView = scrollSpy;
    try {
      const { adapter } = createMockAdapter({ detectedBpm: 120 });
      render(<LocalStudioApp audioAdapter={adapter} bridge={createMockBridge()} />);

      fireEvent.change(screen.getByLabelText(/Selecionar arquivo de áudio local/i), {
        target: {
          files: [new File(['a'], 'teclado-demo.wav', { type: 'audio/wav' })],
        },
      });
      await screen.findByRole('heading', { name: 'teclado-demo.wav' });

      const bpmField = screen.getByLabelText('Ajustar BPM manualmente');
      const rangeSlider = screen.getByRole('slider', { name: /Velocidade/i });

      // Slider (type=range) não deve disparar scrollIntoView ao receber foco
      act(() => {
        rangeSlider.focus();
      });
      await new Promise((resolve) => setTimeout(resolve, 260));
      expect(scrollSpy).not.toHaveBeenCalled();

      // Campo digitável (BPM manual) deve chamar scrollIntoView centralizado após abertura do teclado
      act(() => {
        bpmField.focus();
      });
      await waitFor(() => {
        expect(scrollSpy).toHaveBeenCalledWith({ block: 'center', behavior: 'smooth' });
      });
    } finally {
      HTMLElement.prototype.scrollIntoView = originalScrollIntoView;
    }
  });
});
