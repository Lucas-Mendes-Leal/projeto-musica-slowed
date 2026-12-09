import { getPresetById } from '@slowcore/audio-presets';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from '../src/App.js';

function jsonResponse(body: unknown, status = 200) {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('SlowCore Studio Frontend (V3)', () => {
  const sampleTrack = {
    id: 'track-1',
    title: 'Midnight Drive',
    artist: 'SlowCore Lab',
    album: 'Night Sessions',
    hasCoverArt: true,
    originalFilename: 'midnight-drive.mp3',
    sourcePath: 'data/uploads/midnight-drive.mp3',
    durationSeconds: 185,
    sampleRate: 44100,
    channels: 2,
    detectedBpm: 120,
    createdAt: '2026-12-07T20:00:00.000Z',
    updatedAt: '2026-12-07T20:00:00.000Z',
  };

  let fetchMock: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    vi.restoreAllMocks();
    if (!URL.createObjectURL) {
      Object.defineProperty(URL, 'createObjectURL', {
        writable: true,
        value: vi.fn(() => 'blob:mock-url'),
      });
    } else {
      vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:mock-url');
    }
    if (!URL.revokeObjectURL) {
      Object.defineProperty(URL, 'revokeObjectURL', {
        writable: true,
        value: vi.fn(),
      });
    } else {
      vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => {});
    }

    fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = (init?.method ?? 'GET').toUpperCase();

      if (url === '/api/health') {
        return jsonResponse({
          status: 'ok',
          version: '0.4.0-dev',
          databaseReady: true,
          officialPresetsCount: 13,
        });
      }
      if (url === '/api/dsp/capabilities') {
        return jsonResponse({
          ffmpegAvailable: true,
          ffprobeAvailable: true,
          rubberbandAvailable: true,
          supportedFormats: ['wav', 'flac', 'mp3'],
          targetLufsDefault: -14.0,
        });
      }
      if (url === '/api/tracks' && method === 'GET') {
        return jsonResponse([sampleTrack]);
      }
      if (url.startsWith('/api/tracks/track-1/waveform')) {
        return jsonResponse({
          trackId: 'track-1',
          durationSeconds: 185,
          sampleRate: 44100,
          channels: 2,
          bars: Array.from({ length: 48 }, (_, idx) => ((idx % 5) + 1) * 0.2),
        });
      }
      if (url === '/api/presets/custom' && method === 'GET') {
        return jsonResponse([
          {
            id: 'preset-salvo-1',
            name: 'Slowed Favorito',
            family: 'slowed',
            createdAt: '2026-12-07T20:10:00.000Z',
            settings: { ...getPresetById('slowed-reverb').settings, presetId: 'custom' },
          },
        ]);
      }
      if (url === '/api/presets/custom' && method === 'POST') {
        const body = JSON.parse(String(init?.body)) as {
          name: string;
          family?: string;
          settings: unknown;
        };
        return jsonResponse(
          {
            id: 'preset-novo',
            name: body.name,
            family: body.family ?? 'slowed',
            createdAt: '2026-12-07T21:00:00.000Z',
            settings: body.settings,
          },
          201,
        );
      }
      if (url.startsWith('/api/presets/custom/') && method === 'PUT') {
        const presetId = url.split('/').pop() ?? 'preset-salvo-1';
        const body = JSON.parse(String(init?.body)) as {
          name: string;
          family?: string;
          settings: unknown;
        };
        return jsonResponse({
          id: presetId,
          name: body.name,
          family: body.family ?? 'slowed',
          createdAt: '2026-12-07T20:10:00.000Z',
          settings: body.settings,
        });
      }
      if (url === '/api/presets/import' && method === 'POST') {
        return jsonResponse({
          importedCount: 1,
          createdCount: 1,
          updatedCount: 0,
          presets: [],
        });
      }
      if (url === '/api/presets/export' && method === 'GET') {
        return jsonResponse({
          schemaVersion: 1,
          app: 'slowcore-studio',
          exportedAt: '2026-12-07T21:05:00.000Z',
          presets: [
            {
              id: 'preset-salvo-1',
              name: 'Slowed Favorito',
              createdAt: '2026-12-07T20:10:00.000Z',
              settings: getPresetById('slowed-reverb').settings,
            },
          ],
        });
      }
      if (url === '/api/jobs' && method === 'GET') {
        return jsonResponse([]);
      }
      if (url === '/api/jobs' && method === 'POST') {
        const body = JSON.parse(String(init?.body)) as {
          trackId: string;
          mode: string;
          presetId: string;
          settings: unknown;
          outputFormat: string;
        };
        return jsonResponse(
          {
            id: 'job-1',
            trackId: body.trackId,
            batchId: null,
            status: 'pending',
            mode: body.mode,
            presetId: body.presetId,
            settings: body.settings,
            outputFormat: body.outputFormat,
            outputPath: 'data/outputs/midnight-drive__slowed-reverb.mp3',
            progress: 0,
            errorMessage: null,
            createdAt: '2026-12-07T21:00:00.000Z',
            updatedAt: '2026-12-07T21:00:00.000Z',
          },
          201,
        );
      }
      if (url === '/api/jobs/job-1/run' && method === 'POST') {
        return jsonResponse(
          {
            id: 'job-1',
            trackId: 'track-1',
            batchId: null,
            status: 'completed',
            mode: 'auto',
            presetId: 'slowed-reverb',
            settings: getPresetById('slowed-reverb').settings,
            outputFormat: 'mp3',
            outputPath: 'data/outputs/midnight-drive__slowed-reverb.mp3',
            progress: 100,
            errorMessage: null,
            createdAt: '2026-12-07T21:00:00.000Z',
            updatedAt: '2026-12-07T21:00:02.000Z',
          },
          202,
        );
      }
      if (url === '/api/dsp/auto-settings' && method === 'POST') {
        const body = JSON.parse(String(init?.body)) as {
          presetId: string;
          detectedBpm: number | null;
        };
        return jsonResponse({
          detectedBpm: body.detectedBpm,
          targetBpm: body.detectedBpm ? Math.round(body.detectedBpm * 0.85) : 84,
          recommendedSpeed: 0.84,
          clamped: false,
          explanation: `Calibração automática testada para ${body.presetId} (${body.detectedBpm ?? 'auto'} BPM).`,
          settings: { ...getPresetById('slowed-reverb').settings, speed: 0.84 },
        });
      }
      if (url === '/api/batch/scan' && method === 'POST') {
        return jsonResponse({
          sourceDir: 'D:\\Musicas',
          recursive: false,
          totalFiles: 1,
          files: [
            {
              filename: 'midnight-drive.mp3',
              sourcePath: 'D:\\Musicas\\midnight-drive.mp3',
              extension: '.mp3',
              durationSeconds: 185,
              sampleRate: 44100,
              channels: 2,
              metadata: {
                title: 'Midnight Drive',
                artist: 'SlowCore Lab',
                album: 'Night Sessions',
                albumArtist: null,
                date: '2026',
                genre: 'Synthwave',
                trackNumber: '1',
                comment: null,
                hasCoverArt: true,
                coverMimeType: 'image/jpeg',
              },
            },
          ],
        });
      }
      if (url === '/api/batch/jobs' && method === 'POST') {
        return jsonResponse(
          {
            batchId: 'batch-1',
            sourceDir: 'D:\\Musicas',
            outputDir: 'D:\\Saida',
            total: 1,
            pending: 0,
            running: 1,
            completed: 0,
            failed: 0,
            cancelled: 0,
            overallProgress: 25,
            isDone: false,
            jobs: [
              {
                id: 'job-batch-1',
                trackId: 'track-1',
                batchId: 'batch-1',
                status: 'running',
                mode: 'auto',
                presetId: 'slowed-reverb',
                settings: getPresetById('slowed-reverb').settings,
                outputFormat: 'mp3',
                outputPath: 'D:\\Saida\\midnight-drive__slowed-reverb.mp3',
                progress: 25,
                errorMessage: null,
                createdAt: '2026-12-07T21:00:00.000Z',
                updatedAt: '2026-12-07T21:00:01.000Z',
              },
            ],
          },
          202,
        );
      }
      if (url === '/api/batch/batch-1/cancel' && method === 'POST') {
        return jsonResponse({
          batchId: 'batch-1',
          total: 1,
          pending: 0,
          running: 0,
          completed: 0,
          failed: 0,
          cancelled: 1,
          overallProgress: 100,
          isDone: true,
          jobs: [],
        });
      }
      if (url === '/api/batch/batch-1' && method === 'GET') {
        return jsonResponse({
          batchId: 'batch-1',
          total: 1,
          pending: 0,
          running: 0,
          completed: 1,
          failed: 0,
          cancelled: 0,
          overallProgress: 100,
          isDone: true,
          jobs: [],
        });
      }
      if (url === '/api/video/metadata-copy' && method === 'POST') {
        const body = JSON.parse(String(init?.body)) as { title: string; artist: string | null };
        return jsonResponse({
          suggestedTitle: `${body.artist ? `${body.artist} - ` : ''}${body.title} (Slowed + Reverb)`,
          suggestedDescription: `Créditos da obra original:\n- Artista: ${body.artist ?? 'Original'}`,
          suggestedTags: ['slowed', 'slowcore studio'],
        });
      }
      if (url === '/api/video/upload-visual' && method === 'POST') {
        return jsonResponse(
          {
            filename: 'capa.gif',
            visualPath: 'data/uploads/visuals/capa.gif',
            isGif: true,
            previewUrl: '/api/video/visuals/capa.gif',
          },
          201,
        );
      }
      if (url === '/api/video/export' && method === 'POST') {
        return jsonResponse({
          outputPath: 'data/outputs/midnight_1080p.mp4',
          outputFilename: 'midnight_1080p.mp4',
          downloadUrl: '/api/video/exports/midnight_1080p.mp4?download=1',
          previewUrl: '/api/video/exports/midnight_1080p.mp4',
          videoJobId: 'video-job-1',
          width: 1920,
          height: 1080,
          fps: 30,
          videoCodec: 'h264',
          pixelFormat: 'yuv420p',
          audioCodec: 'aac',
          audioBitrateKbps: 320,
          durationSeconds: 185,
          fileSizeBytes: 2400000,
          usedCoverSource: 'embedded',
          youtubeCopy: {
            suggestedTitle: 'SlowCore Lab - Midnight Drive (Slowed + Reverb)',
            suggestedDescription: 'Créditos da obra original:\n- Artista original: SlowCore Lab',
            suggestedTags: ['slowed', 'slowcore studio'],
          },
        });
      }
      if (url.startsWith('/api/producer/capabilities')) {
        return jsonResponse({
          torchAvailable: true,
          cudaAvailable: true,
          cudaVersion: '12.8',
          deviceName: 'NVIDIA GeForce RTX 3060',
          vramTotalMb: 12288,
          vramFreeMb: 10500,
          demucsAvailable: true,
          musicgenAvailable: true,
          acestepAvailable: true,
          acestepDiffusersAvailable: true,
          acestepServerAvailable: false,
          acestepModelId: 'Runware/acestep-v15-turbo-diffusers',
          recommendedDevice: 'cuda',
          supportedModels: ['htdemucs', 'htdemucs_ft', 'htdemucs_6s'],
        });
      }
      if (url === '/api/producer/styles' && method === 'GET') {
        return jsonResponse([
          {
            id: 'slowed-producer',
            name: 'Slowed + Reverb Produtor',
            category: 'produtor',
            subtitle: 'Voz espaçosa com bateria limpa',
            description: 'Eco separado na voz',
            instrumentsSummary: 'Stems originais tratados',
            recommendedEngine: 'stem-remix',
            defaultSpeed: 0.85,
            defaultCoverStrength: 0.72,
            preservePitch: false,
            subBassBoostDb: 3.5,
            drumPunch: 0.45,
            channels: {},
            promptTemplate: 'atmospheric slowed and reverb',
            suggestedBpmHint: '70 - 95 BPM',
          },
          {
            id: 'jazz-lounge',
            name: 'Jazz Lounge / Clube Noturno',
            category: 'acustico',
            subtitle: 'Contrabaixo acústico quente e piano',
            description: 'Releitura em jazz noturno',
            instrumentsSummary: 'Piano de cauda e contrabaixo',
            recommendedEngine: 'acestep-1.5',
            defaultSpeed: 0.94,
            defaultCoverStrength: 0.52,
            preservePitch: true,
            subBassBoostDb: 1.5,
            drumPunch: 0.15,
            channels: {},
            promptTemplate: 'late night acoustic jazz lounge, upright bass, brushed drums',
            suggestedBpmHint: '82 - 110 BPM',
          },
        ]);
      }
      if (url === '/api/producer/separations' && method === 'GET') {
        return jsonResponse([]);
      }
      if (url === '/api/producer/separate' && method === 'POST') {
        return jsonResponse(
          {
            separationId: 'midnight-drive_abc123',
            trackId: 'track-1',
            title: 'Midnight Drive',
            artist: 'SlowCore Lab',
            modelName: 'htdemucs',
            sampleRate: 44100,
            durationSeconds: 185,
            deviceUsed: 'cuda',
            elapsedSeconds: 3.2,
            peakVramMb: 2150.4,
            stems: [
              {
                stemName: 'vocals',
                label: 'Voz',
                filename: 'vocals.wav',
                filePath: 'data/stems/midnight-drive_abc123/vocals.wav',
                downloadUrl: '/api/producer/stems/midnight-drive_abc123/vocals.wav?download=1',
                previewUrl: '/api/producer/stems/midnight-drive_abc123/vocals.wav',
              },
              {
                stemName: 'drums',
                label: 'Bateria',
                filename: 'drums.wav',
                filePath: 'data/stems/midnight-drive_abc123/drums.wav',
                downloadUrl: '/api/producer/stems/midnight-drive_abc123/drums.wav?download=1',
                previewUrl: '/api/producer/stems/midnight-drive_abc123/drums.wav',
              },
              {
                stemName: 'bass',
                label: 'Baixo',
                filename: 'bass.wav',
                filePath: 'data/stems/midnight-drive_abc123/bass.wav',
                downloadUrl: '/api/producer/stems/midnight-drive_abc123/bass.wav?download=1',
                previewUrl: '/api/producer/stems/midnight-drive_abc123/bass.wav',
              },
              {
                stemName: 'other',
                label: 'Harmonia & Outros',
                filename: 'other.wav',
                filePath: 'data/stems/midnight-drive_abc123/other.wav',
                downloadUrl: '/api/producer/stems/midnight-drive_abc123/other.wav?download=1',
                previewUrl: '/api/producer/stems/midnight-drive_abc123/other.wav',
              },
            ],
            createdAt: '2026-12-07T22:00:00Z',
          },
          201,
        );
      }
      if (url === '/api/producer/mix' && method === 'POST') {
        return jsonResponse({
          outputPath: 'data/outputs/midnight-drive__produtor.mp3',
          outputFilename: 'midnight-drive__produtor.mp3',
          outputFormat: 'mp3',
          previewUrl: '/api/producer/exports/midnight-drive__produtor.mp3',
          downloadUrl: '/api/producer/exports/midnight-drive__produtor.mp3?download=1',
          jobId: 'job-prod-1',
          durationSeconds: 185,
          outputLufs: -14.0,
          outputPeak: 0.89,
          clipped: false,
          elapsedSeconds: 1.4,
        });
      }
      if (url === '/api/producer/style-transfer' && method === 'POST') {
        const body = JSON.parse(String(init?.body)) as {
          engine?: string;
          coverStrength?: number;
        };
        return jsonResponse({
          styleId: 'jazz-lounge',
          styleName: 'Jazz Lounge / Clube Noturno',
          engineUsed: body.engine ?? 'acestep-1.5',
          promptUsed: 'late night acoustic jazz lounge',
          separationId: 'midnight-drive_abc123',
          outputPath: 'data/outputs/midnight-drive__jazz-lounge.mp3',
          outputFilename: 'midnight-drive__jazz-lounge.mp3',
          outputFormat: 'mp3',
          previewUrl: '/api/producer/exports/midnight-drive__jazz-lounge.mp3',
          downloadUrl: '/api/producer/exports/midnight-drive__jazz-lounge.mp3?download=1',
          jobId: 'job-style-1',
          durationSeconds: 30,
          outputLufs: -14.0,
          outputPeak: 0.89,
          clipped: false,
          deviceUsed: 'cuda',
          elapsedSeconds: 4.8,
          peakVramMb: 6400.0,
        });
      }
      return jsonResponse({ detail: `Rota não mapeada no mock: ${url}` }, 404);
    });

    vi.stubGlobal('fetch', fetchMock);
  });

  it('carrega biblioteca, ajusta BPM ÷2/×2, navega waveform por teclado e dispara exportação', async () => {
    const user = userEvent.setup();
    render(<App />);

    await waitFor(() => {
      expect(screen.getByText(/API conectada/i)).toBeInTheDocument();
      expect(screen.getAllByText('Midnight Drive').length).toBeGreaterThan(0);
    });

    expect(screen.getByText('~120 BPM')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '÷2' }));
    await waitFor(() => {
      expect(screen.getByText('~60 BPM')).toBeInTheDocument();
    });

    const slider = screen.getByRole('slider', { name: /Posição da reprodução na forma de onda/i });
    fireEvent.keyDown(slider, { key: 'ArrowRight' });
    expect(Number(slider.getAttribute('aria-valuenow'))).toBeGreaterThan(0);

    await user.click(screen.getByRole('button', { name: /Acelerados/i }));
    expect(screen.getByRole('button', { name: /^Nightcore/i })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Ajuste fino \(Manual\)/i }));
    expect(screen.getByLabelText('Velocidade')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Processar e salvar faixa/i }));
    await waitFor(() => {
      expect(screen.getByRole('link', { name: /Baixar arquivo pronto/i })).toBeInTheDocument();
    });
  });

  it('mistura ambiente no preset de velocidade e manda a mistura na exportacao (Etapa 6.6)', async () => {
    const user = userEvent.setup();
    render(<App />);
    await waitFor(() => {
      expect(screen.getByText(/API conectada/i)).toBeInTheDocument();
      expect(screen.getAllByText('Midnight Drive').length).toBeGreaterThan(0);
    });

    const row = await screen.findByRole('group', { name: /Misturar com ambiente/i });
    const chuva = Array.from(row.querySelectorAll('button')).find((b) => b.textContent === 'Chuva')!;
    await user.click(chuva);
    await waitFor(() => {
      expect(screen.getByTestId('mix-label').textContent).toContain('Chuva');
      expect(chuva.getAttribute('aria-pressed')).toBe('true');
    });

    await user.click(screen.getByRole('button', { name: /Processar e salvar faixa/i }));
    await waitFor(() => {
      const jobCall = fetchMock.mock.calls.find(
        ([url, init]) => url === '/api/jobs' && (init as RequestInit | undefined)?.method === 'POST',
      );
      expect(jobCall).toBeDefined();
      const body = JSON.parse(String((jobCall![1] as RequestInit).body)) as {
        settings: { ambienceId?: string; rainLevel?: number; speed: number };
      };
      expect(body.settings.ambienceId).toBe('rain');
      expect(body.settings.rainLevel).toBe(0.5);
    });

    // lote: o seletor de ambiente vai junto nas configuracoes do lote
    await user.click(screen.getByRole('tab', { name: /Fila em Lote/i }));
    const ambienceSelect = screen.getByLabelText(/Misturar com ambiente/i) as HTMLSelectElement;
    expect(ambienceSelect.disabled).toBe(false);
    await user.selectOptions(ambienceSelect, 'storm');
    await user.selectOptions(screen.getByLabelText(/Preset do lote/i), 'lofi');
    expect(ambienceSelect.disabled).toBe(true);
  });

  it('mistura ate 2 ambientes, apaga o que nao combina e manda os dois (Etapa 7.6)', async () => {
    const user = userEvent.setup();
    render(<App />);
    await waitFor(() => {
      expect(screen.getByText(/API conectada/i)).toBeInTheDocument();
      expect(screen.getAllByText('Midnight Drive').length).toBeGreaterThan(0);
    });

    const row = await screen.findByRole('group', { name: /Misturar com ambiente/i });
    const chip = (name: string) =>
      Array.from(row.querySelectorAll('button')).find((b) => b.textContent === name)!;
    await user.click(chip('Bass Boosted'));
    await waitFor(() => {
      expect(chip('Rádio Antigo').getAttribute('aria-disabled')).toBe('true');
    });
    expect(chip('Rádio Antigo').title).toContain('Rádio Antigo');
    await user.click(chip('Chuva'));
    await waitFor(() => {
      expect(screen.getByTestId('mix-label').textContent).toContain('Bass Boosted + Chuva');
    });
    expect(chip('Fita Cassete').getAttribute('aria-disabled')).toBe('true');
    expect(chip('Fita Cassete').title).toContain('Máximo de 2');

    await user.click(screen.getByRole('button', { name: /Processar e salvar faixa/i }));
    await waitFor(() => {
      const jobCall = fetchMock.mock.calls.find(
        ([url, init]) => url === '/api/jobs' && (init as RequestInit | undefined)?.method === 'POST',
      );
      expect(jobCall).toBeDefined();
      const body = JSON.parse(String((jobCall![1] as RequestInit).body)) as {
        settings: { ambienceId?: string; secondAmbienceId?: string; bassBoostDb: number };
      };
      expect(body.settings.ambienceId).toBe('bass-boost');
      expect(body.settings.secondAmbienceId).toBe('rain');
      expect(body.settings.bassBoostDb).toBe(7);
    });

    // lote: segundo seletor com os que nao combinam desativados
    await user.click(screen.getByRole('tab', { name: /Fila em Lote/i }));
    const first = screen.getByLabelText(/Misturar com ambiente/i) as HTMLSelectElement;
    const second = screen.getByLabelText(/Segundo ambiente/i) as HTMLSelectElement;
    expect(first.value).toBe('bass-boost');
    expect(second.value).toBe('rain');
    const radioOption = Array.from(second.options).find((o) => o.value === 'vintage-radio')!;
    expect(radioOption.disabled).toBe(true);
    await user.selectOptions(first, 'vintage-radio');
    expect(second.value).toBe('rain');
    await user.selectOptions(first, 'underwater');
    expect(second.value).toBe('none');
    await user.selectOptions(first, 'none');
    expect(second.disabled).toBe(true);
  });

  it('mistura ambiente num personalizado Slowed salvo e Nenhum volta a ele (Etapa 7.7)', async () => {
    const user = userEvent.setup();
    render(<App />);
    await waitFor(() => {
      expect(screen.getByText(/API conectada/i)).toBeInTheDocument();
      expect(screen.getAllByText('Midnight Drive').length).toBeGreaterThan(0);
    });

    const saved = await screen.findAllByRole('button', { name: /Slowed Favorito/i });
    await user.click(saved[0]!);
    const row = await screen.findByRole('group', { name: /Misturar com ambiente/i });
    const chip = (name: string) =>
      Array.from(row.querySelectorAll('button')).find((b) => b.textContent === name)!;
    await user.click(chip('Chuva'));
    await waitFor(() => {
      expect(screen.getByTestId('mix-label').textContent).toBe('Slowed Favorito + Chuva');
    });
    expect(chip('Nenhum').title).toContain('personalizado');

    await user.click(screen.getByRole('button', { name: /Processar e salvar faixa/i }));
    await waitFor(() => {
      const jobCall = fetchMock.mock.calls.find(
        ([url, init]) => url === '/api/jobs' && (init as RequestInit | undefined)?.method === 'POST',
      );
      expect(jobCall).toBeDefined();
      const body = JSON.parse(String((jobCall![1] as RequestInit).body)) as {
        settings: { presetId: string; ambienceId?: string; rainLevel?: number };
      };
      expect(body.settings.presetId).toBe('custom');
      expect(body.settings.ambienceId).toBe('rain');
      expect(body.settings.rainLevel).toBeGreaterThan(0);
    });

    await user.click(chip('Nenhum'));
    await waitFor(() => {
      expect(screen.queryByTestId('mix-label')).toBeNull();
    });
    expect(chip('Nenhum').getAttribute('aria-pressed')).toBe('true');
  });

  it('permite escanear pasta, iniciar lote e cancelar na aba Fila em Lote', async () => {
    const user = userEvent.setup();
    render(<App />);

    await waitFor(() => expect(screen.getByText(/API conectada/i)).toBeInTheDocument());

    await user.click(screen.getByRole('tab', { name: /Fila em Lote/i }));
    await user.type(screen.getByLabelText(/Pasta com as músicas originais/i), 'D:\\Musicas');
    await user.type(screen.getByLabelText(/Pasta para salvar as versões prontas/i), 'D:\\Saida');

    await user.click(screen.getByRole('button', { name: /Escanear pasta/i }));
    await waitFor(() => {
      expect(screen.getByText(/Prévia da pasta: 1 arquivo/i)).toBeInTheDocument();
      expect(screen.getByText(/Com capa/i)).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: /Iniciar lote/i }));
    await waitFor(() => {
      expect(screen.getByText(/Monitor do Lote Atual/i)).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: /Cancelar lote/i }));
    await waitFor(() => {
      expect(screen.getByText(/Finalizado/i)).toBeInTheDocument();
    });
  });

  it('salva, importa e exporta presets JSON na aba Presets (JSON)', async () => {
    const user = userEvent.setup();
    const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});

    render(<App />);
    await waitFor(() => expect(screen.getByText(/API conectada/i)).toBeInTheDocument());

    await user.click(screen.getByRole('tab', { name: /Presets \(JSON\)/i }));
    expect(screen.getByText('Slowed Favorito')).toBeInTheDocument();

    await user.type(screen.getByLabelText(/Nome do preset personalizado/i), 'Dream Noturno');
    await user.click(screen.getByRole('button', { name: /Salvar ajuste atual/i }));
    await waitFor(() => {
      expect(screen.getByText('Dream Noturno')).toBeInTheDocument();
    });

    const validJson = JSON.stringify({
      schemaVersion: 1,
      app: 'slowcore-studio',
      exportedAt: '2026-12-07T20:00:00.000Z',
      presets: [
        {
          id: 'importado-1',
          name: 'Slowed Extensão',
          createdAt: '2026-12-07T20:00:00.000Z',
          settings: getPresetById('slowed-reverb').settings,
        },
      ],
    });
    fireEvent.change(screen.getByLabelText(/Ou cole aqui o conteúdo/i), {
      target: { value: validJson },
    });
    await user.click(screen.getByRole('button', { name: /Importar JSON colado/i }));
    await waitFor(() => {
      expect(screen.getByText(/Importação concluída/i)).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: /Exportar presets \(\.JSON\)/i }));
    await waitFor(() => {
      expect(clickSpy).toHaveBeenCalled();
      expect(screen.getByText(/Exportado slowcore-presets\.json/i)).toBeInTheDocument();
    });
  });

  it('gera título/créditos e exporta vídeo MP4 1080p na aba Vídeo YouTube', async () => {
    const user = userEvent.setup();
    render(<App />);
    await waitFor(() => expect(screen.getByText(/API conectada/i)).toBeInTheDocument());

    await user.click(screen.getByRole('tab', { name: /Vídeo YouTube/i }));
    expect(screen.getByText(/Exportador de Vídeo MP4 \(1080p\)/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Gerar sugestão/i }));
    await waitFor(() => {
      expect(screen.getByLabelText(/Título sugerido/i)).toHaveValue(
        'SlowCore Lab - Midnight Drive (Slowed + Reverb)',
      );
    });

    await user.click(screen.getByRole('button', { name: /Exportar Vídeo MP4 \(1080p\)/i }));
    await waitFor(() => {
      expect(screen.getByText(/1920×1080 · 30 fps/i)).toBeInTheDocument();
      expect(screen.getByRole('link', { name: /Baixar vídeo MP4 \(1080p\)/i })).toBeInTheDocument();
    });
  });

  it('exibe GPU RTX 3060, separa stems, mixa no Modo Produtor e aplica Jazz Lounge', async () => {
    const user = userEvent.setup();
    render(<App />);
    await waitFor(() => expect(screen.getByText(/RTX 3060 pronta/i)).toBeInTheDocument());

    await user.click(screen.getByRole('tab', { name: /Modo Produtor \(GPU\)/i }));
    expect(screen.getByText(/GPU CUDA: NVIDIA GeForce RTX 3060/i)).toBeInTheDocument();
    expect(screen.getByText(/ACE-Step 1\.5 \(GPU\) pronto/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Separar Voz e Instrumentos/i }));
    await waitFor(() => {
      expect(screen.getByText(/Pico VRAM: 2150.4 MB/i)).toBeInTheDocument();
      expect(screen.getAllByText('Voz').length).toBeGreaterThan(0);
    });

    await user.click(screen.getByRole('button', { name: /Só Instrumental \(Karaokê\)/i }));
    await user.click(screen.getByRole('button', { name: /Renderizar Mixagem Produtor/i }));
    await waitFor(() => {
      expect(screen.getByRole('link', { name: /Baixar Mixagem Produtor/i })).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: /Jazz Lounge \/ Clube Noturno/i }));
    await user.click(screen.getByRole('button', { name: /Criar Nova Versão/i }));
    await waitFor(() => {
      expect(screen.getByText(/Motor: acestep-1\.5/i)).toBeInTheDocument();
      expect(screen.getByRole('link', { name: /Baixar Versão Estilizada/i })).toBeInTheDocument();
    });
  });

  it('oferece card Personalizado, exibe Ativo em presets salvos e permite Alterar preset', async () => {
    const user = userEvent.setup();
    render(<App />);

    await waitFor(() => expect(screen.getByText(/API conectada/i)).toBeInTheDocument());

    const customCard = screen.getByRole('button', { name: /Personalizado/i });
    await user.click(customCard);
    expect(customCard).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByLabelText('Velocidade')).toBeInTheDocument();

    const savedCard = screen.getByRole('button', { name: /^Slowed Favorito/i });
    await user.click(savedCard);
    expect(savedCard).toHaveAttribute('aria-pressed', 'true');
    expect(customCard).toHaveAttribute('aria-pressed', 'false');

    await user.click(screen.getByRole('button', { name: /Alterar preset Slowed Favorito/i }));
    const editName = screen.getByLabelText(/Nome do preset na mesa de áudio/i);
    await user.clear(editName);
    await user.type(editName, 'Nightcore Editado');
    await user.selectOptions(
      screen.getByLabelText(/Categoria do preset na mesa de áudio/i),
      'nightcore',
    );
    await user.click(screen.getByRole('button', { name: /Salvar alterações/i }));

    await waitFor(() => {
      expect(screen.getByText('Nightcore Editado')).toBeInTheDocument();
    });
  });
});
