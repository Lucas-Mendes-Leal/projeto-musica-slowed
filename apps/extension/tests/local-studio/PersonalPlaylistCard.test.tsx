import { act, fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type {
  AndroidBridgeGlobalScope,
  PersonalPlaylistTrack,
  SlowCoreAndroidBridge,
} from '../../src/android/androidBridge';
import { PersonalPlaylistCard } from '../../src/local-studio/components/PersonalPlaylistCard';

function sampleTracks(): PersonalPlaylistTrack[] {
  return [
    {
      id: 'yt-abc1234',
      title: 'Tema Acústico Teste',
      author: 'Canal Demo',
      durationSeconds: 185,
      sourceUrl: 'https://www.youtube.com/watch?v=abc1234',
      videoId: 'abc1234',
      fileName: 'yt_abc1234.opus',
      mimeType: 'audio/ogg',
      sizeBytes: 2_621_440,
      addedAtMs: 1_700_000_000_000,
      audioUrl: 'https://appassets.androidplatform.net/playlist/yt_abc1234.opus',
      thumbnailUrl: 'https://appassets.androidplatform.net/playlist/thumb_abc1234.jpg',
      audioBitrateKbps: 256,
    },
    {
      id: 'yt-xyz9876',
      title: 'Segunda Faixa',
      author: 'Outro Canal',
      durationSeconds: 92,
      sourceUrl: 'https://www.youtube.com/watch?v=xyz9876',
      videoId: 'xyz9876',
      fileName: 'yt_xyz9876.opus',
      mimeType: 'audio/ogg',
      sizeBytes: 1_048_576,
      addedAtMs: 1_700_000_001_000,
      audioUrl: 'https://appassets.androidplatform.net/playlist/yt_xyz9876.opus',
      thumbnailUrl: '',
      audioBitrateKbps: 160,
    },
  ];
}

describe('PersonalPlaylistCard', () => {
  it('nao aparece fora do APK Android (extensao no PC)', () => {
    const { container } = render(
      <PersonalPlaylistCard
        bridge={null}
        onPlayTracks={vi.fn()}
        onAddTrackToQueue={vi.fn()}
      />,
    );
    expect(container).toBeEmptyDOMElement();
  });

  it('baixa link do YouTube, exibe progresso em tempo real e permite cancelar', () => {
    let statusJson = JSON.stringify({
      stage: 'IDLE',
      progressPercent: 0,
      etaSeconds: -1,
      message: '',
      sourceUrl: '',
      trackId: null,
      errorMessage: null,
      busy: false,
    });
    const startYoutubeAudioDownload = vi.fn(() => {
      statusJson = JSON.stringify({
        stage: 'DOWNLOADING',
        progressPercent: 45,
        etaSeconds: 3,
        message: 'Baixando áudio (45%)...',
        sourceUrl: 'https://youtu.be/demo12345',
        trackId: null,
        errorMessage: null,
        busy: true,
      });
      return true;
    });
    const cancelYoutubeAudioDownload = vi.fn(() => {
      statusJson = JSON.stringify({
        stage: 'CANCELLED',
        progressPercent: 0,
        etaSeconds: -1,
        message: 'Download cancelado.',
        sourceUrl: '',
        trackId: null,
        errorMessage: null,
        busy: false,
      });
      return true;
    });

    const bridge: SlowCoreAndroidBridge = {
      getPersonalPlaylistJson: vi.fn(() => '[]'),
      getYoutubeDownloadStatusJson: vi.fn(() => statusJson),
      startYoutubeAudioDownload,
      cancelYoutubeAudioDownload,
      updateYoutubeDownloaderEngine: vi.fn(() => true),
    };

    render(
      <PersonalPlaylistCard
        bridge={bridge}
        onPlayTracks={vi.fn()}
        onAddTrackToQueue={vi.fn()}
      />,
    );

    const input = screen.getByLabelText('Link do vídeo do YouTube');
    fireEvent.change(input, { target: { value: 'https://youtu.be/demo12345' } });
    fireEvent.click(screen.getByRole('button', { name: 'Baixar áudio' }));

    expect(startYoutubeAudioDownload).toHaveBeenCalledWith('https://youtu.be/demo12345', '');
    expect(screen.getByText('Baixando áudio (45%)...')).toBeInTheDocument();
    expect(screen.getByText('45%')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Cancelar' }));
    expect(cancelYoutubeAudioDownload).toHaveBeenCalledTimes(1);
    expect(screen.getByText('Download cancelado.')).toBeInTheDocument();
  });

  it('toca, adiciona a fila, reordena, salva em Downloads e remove faixas via bridge', () => {
    let tracks = sampleTracks();
    const bridge: SlowCoreAndroidBridge = {
      getPersonalPlaylistJson: vi.fn(() => JSON.stringify(tracks)),
      getYoutubeDownloadStatusJson: vi.fn(() => ''),
      startYoutubeAudioDownload: vi.fn(() => true),
      removePersonalPlaylistTrack: vi.fn((id: string) => {
        tracks = tracks.filter((t) => t.id !== id);
        return true;
      }),
      movePersonalPlaylistTrack: vi.fn((id: string, dir: number) => {
        const idx = tracks.findIndex((t) => t.id === id);
        const target = idx + dir;
        if (idx >= 0 && target >= 0 && target < tracks.length) {
          const copy = [...tracks];
          const [moved] = copy.splice(idx, 1);
          copy.splice(target, 0, moved!);
          tracks = copy;
        }
        return true;
      }),
      exportPersonalPlaylistTrackToDownloads: vi.fn(() => true),
      updateYoutubeDownloaderEngine: vi.fn(() => true),
    };

    const onPlayTracks = vi.fn();
    const onAddTrackToQueue = vi.fn();

    render(
      <PersonalPlaylistCard
        bridge={bridge}
        onPlayTracks={onPlayTracks}
        onAddTrackToQueue={onAddTrackToQueue}
      />,
    );

    expect(screen.getByText('Salvas no aparelho (2 faixas)')).toBeInTheDocument();
    expect(screen.getByText(/Tema Acústico Teste/)).toBeInTheDocument();
    expect(screen.getByText('Canal: Canal Demo')).toBeInTheDocument();
    expect(screen.getByText('OPUS · 256 kbps ★ · 03:05 · 2.5 MB')).toBeInTheDocument();
    expect(screen.getByText('OPUS · 160 kbps · 01:32 · 1.0 MB')).toBeInTheDocument();
    const coverImg = screen.getByAltText('Capa de Tema Acústico Teste') as HTMLImageElement;
    expect(coverImg.src).toBe(
      'https://appassets.androidplatform.net/playlist/thumb_abc1234.jpg',
    );
    const fallbackCoverImg = screen.getByAltText('Capa de Segunda Faixa') as HTMLImageElement;
    expect(fallbackCoverImg.src).toBe('https://i.ytimg.com/vi/xyz9876/hqdefault.jpg');

    fireEvent.click(screen.getByRole('button', { name: 'Tocar playlist' }));
    expect(onPlayTracks).toHaveBeenCalledWith(tracks, 0);

    fireEvent.click(screen.getByRole('button', { name: 'Adicionar Segunda Faixa à fila' }));
    expect(onAddTrackToQueue).toHaveBeenCalledWith(tracks[1]);

    // Atualiza reatividade pelo hook global disparado pelo MainActivity
    act(() => {
      (globalThis as unknown as AndroidBridgeGlobalScope).__SLOWCORE_PLAYLIST_UPDATED__?.();
    });

    fireEvent.click(screen.getByRole('button', { name: 'Organizar' }));
    fireEvent.click(screen.getByRole('button', { name: 'Subir Segunda Faixa' }));
    expect(bridge.movePersonalPlaylistTrack).toHaveBeenCalledWith('yt-xyz9876', -1);

    fireEvent.click(
      screen.getByRole('button', { name: 'Salvar Tema Acústico Teste em Downloads' }),
    );
    expect(bridge.exportPersonalPlaylistTrackToDownloads).toHaveBeenCalledWith('yt-abc1234');

    fireEvent.click(screen.getByRole('button', { name: 'Excluir Tema Acústico Teste' }));
    expect(bridge.removePersonalPlaylistTrack).toHaveBeenCalledWith('yt-abc1234');
    expect(screen.getByText('Salvas no aparelho (1 faixa)')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Atualizar baixador' }));
    expect(bridge.updateYoutubeDownloaderEngine).toHaveBeenCalledTimes(1);
  });

  it('mostra status da conta YouTube para Premium 256 kbps e alterna uso nos downloads', () => {
    let accountJson = JSON.stringify({ loggedIn: false, useAccount: true });
    const switchTab = vi.fn();
    const setUseYouTubeAccountForDownloads = vi.fn((enabled: boolean) => {
      accountJson = JSON.stringify({ loggedIn: true, useAccount: enabled });
      return true;
    });

    const bridge: SlowCoreAndroidBridge = {
      getPersonalPlaylistJson: vi.fn(() => '[]'),
      getYoutubeDownloadStatusJson: vi.fn(() => ''),
      startYoutubeAudioDownload: vi.fn(() => true),
      getYouTubeAccountStatusJson: vi.fn(() => accountJson),
      setUseYouTubeAccountForDownloads,
      switchTab,
    };

    render(
      <PersonalPlaylistCard
        bridge={bridge}
        onPlayTracks={vi.fn()}
        onAddTrackToQueue={vi.fn()}
      />,
    );

    expect(
      screen.getByText(/Entre na sua conta YouTube se tiver Premium/),
    ).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Entrar no YouTube' }));
    expect(switchTab).toHaveBeenCalledWith('youtube');

    accountJson = JSON.stringify({ loggedIn: true, useAccount: true });
    act(() => {
      (globalThis as unknown as AndroidBridgeGlobalScope).__SLOWCORE_PLAYLIST_UPDATED__?.();
    });

    expect(
      screen.getByText(/Conta YouTube conectada \(qualidade máxima quando disponível\)/),
    ).toBeInTheDocument();
    const toggle = screen.getByRole('checkbox', { name: 'Usar conta nos downloads' });
    expect(toggle).toBeChecked();
    fireEvent.click(toggle);
    expect(setUseYouTubeAccountForDownloads).toHaveBeenCalledWith(false);
  });
});
