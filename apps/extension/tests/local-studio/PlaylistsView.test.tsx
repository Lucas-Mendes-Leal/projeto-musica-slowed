import { fireEvent, render, screen, within } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type {
  PersonalPlaylistTrack,
  SlowCoreAndroidBridge,
  UserPlaylistCollection,
} from '../../src/android/androidBridge';
import { PlaylistsView } from '../../src/local-studio/components/PlaylistsView';

function sampleTracks(): PersonalPlaylistTrack[] {
  return [
    {
      id: 'yt-a1',
      title: 'Melodia Sintética',
      author: 'Canal Áudio',
      durationSeconds: 190,
      sourceUrl: 'https://www.youtube.com/watch?v=a1',
      videoId: 'a1',
      fileName: 'yt_a1.opus',
      mimeType: 'audio/ogg',
      sizeBytes: 2_000_000,
      addedAtMs: 1_000,
      audioUrl: 'https://appassets.androidplatform.net/playlist/yt_a1.opus',
      thumbnailUrl: 'https://appassets.androidplatform.net/playlist/thumb_a1.jpg',
      audioBitrateKbps: 160,
    },
    {
      id: 'yt-b2',
      title: 'Batida Noturna',
      author: 'Estúdio Fictício',
      durationSeconds: 210,
      sourceUrl: 'https://www.youtube.com/watch?v=b2',
      videoId: 'b2',
      fileName: 'yt_b2.opus',
      mimeType: 'audio/ogg',
      sizeBytes: 2_400_000,
      addedAtMs: 2_000,
      audioUrl: 'https://appassets.androidplatform.net/playlist/yt_b2.opus',
      thumbnailUrl: 'https://appassets.androidplatform.net/playlist/thumb_b2.jpg',
      audioBitrateKbps: 256,
    },
  ];
}

function createMockPlaylistBridge(initialPlaylists?: UserPlaylistCollection[]) {
  let tracks = sampleTracks();
  let playlists: UserPlaylistCollection[] = initialPlaylists ?? [
    {
      id: 'favorites',
      name: 'Favoritas',
      color: '#EC4899',
      coverTrackId: '',
      isFavorites: true,
      effect: null,
      trackIds: ['yt-a1'],
      createdAtMs: 0,
      updatedAtMs: 0,
    },
    {
      id: 'pl-estudo',
      name: 'Estudo Calmo',
      color: '#06B6D4',
      coverTrackId: '',
      isFavorites: false,
      effect: { presetId: 'slowed-reverb', ambiences: ['rain'] },
      trackIds: ['yt-a1', 'yt-b2'],
      createdAtMs: 100,
      updatedAtMs: 100,
    },
  ];

  const bridge: SlowCoreAndroidBridge = {
    getPersonalPlaylistJson: vi.fn(() => JSON.stringify(tracks)),
    getPlaylistsJson: vi.fn(() => JSON.stringify(playlists)),
    getYoutubeDownloadStatusJson: vi.fn(() => ''),
    startYoutubeAudioDownload: vi.fn(() => true),
    savePlaylist: vi.fn((payloadJson: string) => {
      const payload = JSON.parse(payloadJson) as {
        id?: string | null;
        name: string;
        color?: string;
        coverTrackId?: string;
      };
      if (payload.id) {
        playlists = playlists.map((p) =>
          p.id === payload.id
            ? {
                ...p,
                name: payload.name,
                color: payload.color ?? p.color,
                coverTrackId: payload.coverTrackId ?? '',
              }
            : p,
        );
        return payload.id;
      }
      const created: UserPlaylistCollection = {
        id: 'pl-nova',
        name: payload.name,
        color: payload.color ?? '#8B5CF6',
        coverTrackId: payload.coverTrackId ?? '',
        isFavorites: false,
        effect: null,
        trackIds: [],
        createdAtMs: 500,
        updatedAtMs: 500,
      };
      playlists = [...playlists, created];
      return created.id;
    }),
    deletePlaylist: vi.fn((id: string) => {
      if (id === 'favorites') return false;
      playlists = playlists.filter((p) => p.id !== id);
      return true;
    }),
    setPlaylistTracks: vi.fn((playlistId: string, trackIdsJson: string) => {
      const ids = JSON.parse(trackIdsJson) as string[];
      playlists = playlists.map((p) => (p.id === playlistId ? { ...p, trackIds: ids } : p));
      return true;
    }),
    removePersonalPlaylistTrack: vi.fn((trackId: string) => {
      tracks = tracks.filter((t) => t.id !== trackId);
      playlists = playlists.map((p) => ({
        ...p,
        trackIds: p.trackIds.filter((id) => id !== trackId),
      }));
      return true;
    }),
  };

  return { bridge };
}

describe('PlaylistsView (Etapa 12.3)', () => {
  it('exibe Todas as músicas, Favoritas, playlists com selo de efeito e busca sem acento', () => {
    const { bridge } = createMockPlaylistBridge();
    render(
      <PlaylistsView
        bridge={bridge}
        nowPlaying={null}
        isPlaying={false}
        hasNext={false}
        activeEffectLabel="Slowed + Reverb · 0.85x"
        onPlayTracks={vi.fn()}
        onAddTrackToQueue={vi.fn()}
        onTogglePlay={vi.fn()}
        onNext={vi.fn()}
        onOpenStudio={vi.fn()}
      />,
    );

    expect(screen.getByText('Todas as músicas')).toBeInTheDocument();
    expect(screen.getByText('2 músicas no aparelho')).toBeInTheDocument();
    expect(screen.getByText('Favoritas')).toBeInTheDocument();
    expect(screen.getByText('Estudo Calmo')).toBeInTheDocument();
    expect(screen.getByText('Slowed + Reverb + Chuva')).toBeInTheDocument();

    // Busca sem acento e minúscula encontra faixa e canal
    const search = screen.getByLabelText('Buscar músicas ou playlists');
    fireEvent.change(search, { target: { value: 'sintetica' } });
    const results = screen.getByLabelText('Resultados nas músicas');
    expect(within(results).getByText('Melodia Sintética')).toBeInTheDocument();
    expect(within(results).queryByText('Batida Noturna')).toBeNull();

    fireEvent.change(search, { target: { value: 'ficticio' } });
    expect(within(results).getByText('Batida Noturna')).toBeInTheDocument();
  });

  it('cria playlist com nome, cor e capa, edita, protege Favoritas e confirma exclusao', () => {
    const { bridge } = createMockPlaylistBridge();
    render(
      <PlaylistsView
        bridge={bridge}
        nowPlaying={null}
        isPlaying={false}
        hasNext={false}
        activeEffectLabel="Slowed + Reverb · 0.85x"
        onPlayTracks={vi.fn()}
        onAddTrackToQueue={vi.fn()}
        onTogglePlay={vi.fn()}
        onNext={vi.fn()}
        onOpenStudio={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Nova playlist' }));
    fireEvent.change(screen.getByLabelText('Nome da playlist'), {
      target: { value: 'Foco Noturno' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Cor #10B981' }));
    fireEvent.click(screen.getByRole('button', { name: 'Usar capa de Batida Noturna' }));
    fireEvent.click(screen.getByRole('button', { name: 'Salvar playlist' }));

    expect(bridge.savePlaylist).toHaveBeenCalledWith(
      JSON.stringify({
        id: null,
        name: 'Foco Noturno',
        color: '#10B981',
        coverTrackId: 'yt-b2',
        effect: null,
      }),
    );
    expect(screen.getByText('Foco Noturno')).toBeInTheDocument();

    // Favoritas pode ser editada, mas nunca excluída
    fireEvent.click(screen.getByRole('button', { name: 'Editar Favoritas' }));
    expect(screen.queryByRole('button', { name: 'Excluir playlist' })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Fechar edição da playlist' }));

    // Playlist normal pede confirmação antes de excluir
    fireEvent.click(screen.getByRole('button', { name: 'Editar Estudo Calmo' }));
    fireEvent.click(screen.getByRole('button', { name: 'Excluir playlist' }));
    expect(bridge.deletePlaylist).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Confirmar exclusão' }));
    expect(bridge.deletePlaylist).toHaveBeenCalledWith('pl-estudo');
    expect(screen.queryByText('Estudo Calmo')).toBeNull();
  });

  it('pede confirmacao antes de excluir do aparelho em Todas as músicas e renderiza mini tocador', () => {
    const { bridge } = createMockPlaylistBridge();
    const onTogglePlay = vi.fn();
    const onNext = vi.fn();
    const onOpenStudio = vi.fn();

    render(
      <PlaylistsView
        bridge={bridge}
        nowPlaying={{ title: 'Melodia Sintética', thumbnailUrl: 'https://appassets.androidplatform.net/playlist/thumb_a1.jpg' }}
        isPlaying
        hasNext
        activeEffectLabel="Nightcore · 1.28x"
        onPlayTracks={vi.fn()}
        onAddTrackToQueue={vi.fn()}
        onTogglePlay={onTogglePlay}
        onNext={onNext}
        onOpenStudio={onOpenStudio}
      />,
    );

    // Mini tocador embaixo
    const mini = screen.getByLabelText('Tocador em execução');
    expect(within(mini).getByText('Melodia Sintética')).toBeInTheDocument();
    expect(within(mini).getByText('Nightcore · 1.28x')).toBeInTheDocument();
    fireEvent.click(within(mini).getByRole('button', { name: 'Pausar' }));
    expect(onTogglePlay).toHaveBeenCalledTimes(1);
    fireEvent.click(within(mini).getByRole('button', { name: 'Próxima' }));
    expect(onNext).toHaveBeenCalledTimes(1);
    fireEvent.click(within(mini).getByRole('button', { name: /Abrir efeitos/i }));
    expect(onOpenStudio).toHaveBeenCalledTimes(1);

    // Abrir Todas as músicas e testar confirmação de exclusão do aparelho
    fireEvent.click(screen.getByRole('button', { name: /Todas as músicas.*no aparelho/i }));
    fireEvent.click(screen.getByRole('button', { name: 'Excluir Melodia Sintética do aparelho' }));
    expect(bridge.removePersonalPlaylistTrack).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Confirmar exclusão' }));
    expect(bridge.removePersonalPlaylistTrack).toHaveBeenCalledWith('yt-a1');
  });
});
