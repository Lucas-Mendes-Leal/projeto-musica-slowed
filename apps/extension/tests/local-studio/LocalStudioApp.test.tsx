import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import {
  getPresetById,
  type AudioSettings,
  type SpectralProfile,
} from '@slowcore/audio-presets';
import type { PopupBridge } from '../../src/popup/api';
import type {
  LocalPlayerController,
  LocalPlayerState,
  LocalStudioAudioAdapter,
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

  const controller: LocalPlayerController = {
    loadBuffer,
    applySettings,
    setCompareOriginal,
    play,
    pause,
    seek,
    getCurrentTime: () => state.currentTime,
    getState: () => state,
    onStateChange: (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    dispose,
  };

  return {
    controller,
    loadBuffer,
    applySettings,
    setCompareOriginal,
    play,
    pause,
    seek,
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

function createMockBridge(): PopupBridge {
  return {
    async send() {
      return {
        state: {
          activeSettings: getPresetById('normal').settings,
          lastActivePresetId: 'slowed-reverb',
          perVideoSettings: {},
          customPresets: [],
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
    expect(screen.getByRole('button', { name: /Lo-Fi Vinil/i })).toBeInTheDocument();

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
});
