import { getPresetById, type CustomPreset } from '@slowcore/audio-presets';
import { act, fireEvent, render, screen, within } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type {
  AndroidBridgeGlobalScope,
  PersonalPlaylistTrack,
  PlaylistEffectConfig,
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
        effect?: PlaylistEffectConfig | null;
      };
      if (payload.id) {
        playlists = playlists.map((p) =>
          p.id === payload.id
            ? {
                ...p,
                name: payload.name,
                color: payload.color ?? p.color,
                coverTrackId: payload.coverTrackId ?? '',
                effect: payload.effect === undefined ? p.effect : payload.effect,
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
        effect: payload.effect ?? null,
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

    return { bridge, setTracks: (next: PersonalPlaylistTrack[]) => { tracks = next; } };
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
    expect(screen.getByRole('button', { name: /Todas as músicas.*2 músicas/i })).toBeInTheDocument();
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

    fireEvent.click(screen.getByRole('button', { name: 'Mais ações de playlists' }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Nova playlist' }));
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

    // Abrir Todas as músicas e testar confirmação de exclusão do aparelho pela folha ⋯
    fireEvent.click(screen.getByRole('button', { name: /Todas as músicas.*2 músicas/i }));
    fireEvent.click(screen.getByRole('button', { name: 'Mais ações de Melodia Sintética' }));
    fireEvent.click(screen.getByRole('button', { name: 'Excluir Melodia Sintética do aparelho' }));
    expect(bridge.removePersonalPlaylistTrack).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Confirmar exclusão' }));
    expect(bridge.removePersonalPlaylistTrack).toHaveBeenCalledWith('yt-a1');
  });
});

describe('PlaylistsView · Dentro da playlist (Etapa 12.4)', () => {
  const extraTracks: PersonalPlaylistTrack[] = [
    ...sampleTracks(),
    {
      id: 'yt-c3',
      title: 'Brisa Única',
      author: 'Selo Sintético',
      durationSeconds: 175,
      sourceUrl: 'https://www.youtube.com/watch?v=c3',
      videoId: 'c3',
      fileName: 'yt_c3.opus',
      mimeType: 'audio/ogg',
      sizeBytes: 1_900_000,
      addedAtMs: 3_000,
      audioUrl: 'https://appassets.androidplatform.net/playlist/yt_c3.opus',
      thumbnailUrl: 'https://appassets.androidplatform.net/playlist/thumb_c3.jpg',
      audioBitrateKbps: 192,
    },
    {
      id: 'yt-d4',
      title: 'Eco Lunar',
      author: 'Projeto Fictício',
      durationSeconds: 230,
      sourceUrl: 'https://www.youtube.com/watch?v=d4',
      videoId: 'd4',
      fileName: 'yt_d4.opus',
      mimeType: 'audio/ogg',
      sizeBytes: 2_600_000,
      addedAtMs: 4_000,
      audioUrl: 'https://appassets.androidplatform.net/playlist/yt_d4.opus',
      thumbnailUrl: 'https://appassets.androidplatform.net/playlist/thumb_d4.jpg',
      audioBitrateKbps: 256,
    },
  ];

  const customPreset: CustomPreset = {
    id: 'custom-madrugada',
    name: 'Madrugada Suave',
    family: 'slowed',
    createdAt: '2026-12-12T00:00:00.000Z',
    settings: {
      ...getPresetById('slowed-reverb').settings,
      presetId: 'custom',
      speed: 0.82,
    },
  };

  it('toca em ordem ou aleatório, busca sem acento, adiciona várias, reordena, favorita e escolhe efeito', async () => {
    const initialPlaylists: UserPlaylistCollection[] = [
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
    const { bridge, setTracks } = createMockPlaylistBridge(initialPlaylists);
    setTracks(extraTracks);

    const onPlayTracks = vi.fn();
    render(
      <PlaylistsView
        bridge={bridge}
        customPresets={[customPreset]}
        nowPlaying={null}
        isPlaying={false}
        hasNext={false}
        activeEffectLabel="Slowed + Reverb · 0.85x"
        onPlayTracks={onPlayTracks}
        onAddTrackToQueue={vi.fn()}
        onTogglePlay={vi.fn()}
        onNext={vi.fn()}
        onOpenStudio={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: /^Estudo Calmo/i }));

    // Tocar em ordem e Tocar aleatório levam o efeito da playlist
    fireEvent.click(screen.getByRole('button', { name: 'Tocar' }));
    expect(onPlayTracks).toHaveBeenLastCalledWith(
      expect.arrayContaining([
        expect.objectContaining({ id: 'yt-a1' }),
        expect.objectContaining({ id: 'yt-b2' }),
      ]),
      0,
      {
        shuffle: false,
        effect: { presetId: 'slowed-reverb', ambiences: ['rain'] },
      },
    );

    fireEvent.click(screen.getByRole('button', { name: 'Aleatório' }));
    expect(onPlayTracks).toHaveBeenLastCalledWith(expect.any(Array), 0, {
      shuffle: true,
      effect: { presetId: 'slowed-reverb', ambiences: ['rain'] },
    });

    // Busca sem acentos dentro da playlist por música e canal (recolhida por padrão)
    fireEvent.click(screen.getByRole('button', { name: 'Abrir busca na playlist' }));
    const insideSearch = screen.getByLabelText('Buscar nesta playlist');
    fireEvent.change(insideSearch, { target: { value: 'ficticio' } });
    const list = screen.getByLabelText('Faixas da playlist');
    expect(within(list).getByText(/Batida Noturna/)).toBeInTheDocument();
    expect(within(list).queryByText(/Melodia Sintética/)).toBeNull();
    fireEvent.change(insideSearch, { target: { value: '' } });

    // Coração adiciona e remove de Favoritas pela folha ⋯
    fireEvent.click(screen.getByRole('button', { name: 'Mais ações de Batida Noturna' }));
    fireEvent.click(screen.getByRole('button', { name: 'Adicionar Batida Noturna a Favoritas' }));
    expect(bridge.setPlaylistTracks).toHaveBeenCalledWith(
      'favorites',
      JSON.stringify(['yt-a1', 'yt-b2']),
    );
    fireEvent.click(screen.getByRole('button', { name: 'Mais ações de Batida Noturna' }));
    fireEvent.click(screen.getByRole('button', { name: 'Remover Batida Noturna de Favoritas' }));
    expect(bridge.setPlaylistTracks).toHaveBeenLastCalledWith(
      'favorites',
      JSON.stringify(['yt-a1']),
    );

    // Adicionar várias músicas de uma vez com busca sem acento
    fireEvent.click(screen.getByRole('button', { name: 'Mais ações da playlist' }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Adicionar músicas' }));
    const picker = await screen.findByLabelText('Adicionar músicas em Estudo Calmo');
    fireEvent.change(within(picker).getByLabelText('Buscar músicas para adicionar'), {
      target: { value: 'unica' },
    });
    fireEvent.click(within(picker).getByText('Brisa Única'));
    fireEvent.change(within(picker).getByLabelText('Buscar músicas para adicionar'), {
      target: { value: '' },
    });
    fireEvent.click(within(picker).getByText('Eco Lunar'));
    fireEvent.click(within(picker).getByRole('button', { name: /Adicionar \(2\)/ }));
    expect(bridge.setPlaylistTracks).toHaveBeenLastCalledWith(
      'pl-estudo',
      JSON.stringify(['yt-a1', 'yt-b2', 'yt-c3', 'yt-d4']),
    );

    // Reordenar faixas dentro da playlist
    fireEvent.click(screen.getByRole('button', { name: 'Mais ações da playlist' }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Organizar' }));
    fireEvent.click(screen.getByRole('button', { name: 'Descer Melodia Sintética' }));
    expect(bridge.setPlaylistTracks).toHaveBeenLastCalledWith(
      'pl-estudo',
      JSON.stringify(['yt-b2', 'yt-a1', 'yt-c3', 'yt-d4']),
    );

    // Escolher efeito por playlist: oficial + até 2 ambientes + personalizado salvo
    fireEvent.click(screen.getByRole('button', { name: 'Alterar efeito' }));
    const pickerBox = screen.getByLabelText('Seletor de efeito da playlist');
    const mixGroup = within(pickerBox).getByRole('group', { name: 'Misturar ambientes na playlist' });
    // Com Chuva marcada, Debaixo d'Água é bloqueado por regra de combinação
    expect(within(mixGroup).getByRole('button', { name: "Debaixo d'Água" })).toBeDisabled();
    fireEvent.click(within(mixGroup).getByRole('button', { name: 'Bass Boosted' }));
    // Já com 2 ambientes (Bass Boosted + Chuva), um terceiro grupo fica bloqueado
    expect(within(mixGroup).getByRole('button', { name: 'Lo-Fi Vinil' })).toBeDisabled();
    expect(bridge.savePlaylist).toHaveBeenLastCalledWith(
      JSON.stringify({
        id: 'pl-estudo',
        name: 'Estudo Calmo',
        color: '#06B6D4',
        coverTrackId: '',
        effect: { presetId: 'slowed-reverb', ambiences: ['bass-boost', 'rain'] },
      }),
    );

    fireEvent.click(within(pickerBox).getByRole('button', { name: 'Madrugada Suave' }));
    expect(bridge.savePlaylist).toHaveBeenLastCalledWith(
      JSON.stringify({
        id: 'pl-estudo',
        name: 'Estudo Calmo',
        color: '#06B6D4',
        coverTrackId: '',
        effect: {
          presetId: 'custom',
          customPresetId: 'custom-madrugada',
          ambiences: ['bass-boost', 'rain'],
        },
      }),
    );
  });

  it('permite escolher um ou dois ambientes sem velocidade e preserva a mistura ao escolher velocidade', () => {
    const initialPlaylists: UserPlaylistCollection[] = [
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
        id: 'pl-ambientes',
        name: 'Ambientes Calmos',
        color: '#06B6D4',
        coverTrackId: '',
        isFavorites: false,
        effect: null,
        trackIds: ['yt-a1', 'yt-b2'],
        createdAtMs: 100,
        updatedAtMs: 100,
      },
    ];
    const { bridge } = createMockPlaylistBridge(initialPlaylists);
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

    fireEvent.click(screen.getByRole('button', { name: /^Ambientes Calmos/i }));
    fireEvent.click(screen.getByRole('button', { name: 'Alterar efeito' }));
    const pickerBox = screen.getByLabelText('Seletor de efeito da playlist');
    const mixGroup = within(pickerBox).getByRole('group', {
      name: 'Misturar ambientes na playlist',
    });

    fireEvent.click(within(mixGroup).getByRole('button', { name: 'Lo-Fi Vinil' }));
    expect(bridge.savePlaylist).toHaveBeenLastCalledWith(
      JSON.stringify({
        id: 'pl-ambientes',
        name: 'Ambientes Calmos',
        color: '#06B6D4',
        coverTrackId: '',
        effect: { presetId: 'normal', ambiences: ['lofi'] },
      }),
    );

    fireEvent.click(within(mixGroup).getByRole('button', { name: 'Chuva' }));
    expect(bridge.savePlaylist).toHaveBeenLastCalledWith(
      JSON.stringify({
        id: 'pl-ambientes',
        name: 'Ambientes Calmos',
        color: '#06B6D4',
        coverTrackId: '',
        effect: { presetId: 'normal', ambiences: ['lofi', 'rain'] },
      }),
    );

    fireEvent.click(within(pickerBox).getByRole('button', { name: 'Nightcore' }));
    expect(bridge.savePlaylist).toHaveBeenLastCalledWith(
      JSON.stringify({
        id: 'pl-ambientes',
        name: 'Ambientes Calmos',
        color: '#06B6D4',
        coverTrackId: '',
        effect: { presetId: 'nightcore', ambiences: ['lofi', 'rain'] },
      }),
    );

    fireEvent.click(within(mixGroup).getByRole('button', { name: 'Chuva' }));
    expect(bridge.savePlaylist).toHaveBeenLastCalledWith(
      JSON.stringify({
        id: 'pl-ambientes',
        name: 'Ambientes Calmos',
        color: '#06B6D4',
        coverTrackId: '',
        effect: { presetId: 'nightcore', ambiences: ['lofi'] },
      }),
    );
  });

});

describe('PlaylistsView · Atalho pós-download (Etapa 12.5)', () => {
  it('mostra botão Adicionar a uma playlist apenas quando o download termina com trackId', () => {
    const { bridge } = createMockPlaylistBridge();
    const openAddToPlaylistDialog = vi.fn(() => true);
    bridge.openAddToPlaylistDialog = openAddToPlaylistDialog;
    bridge.getYoutubeDownloadStatusJson = vi.fn(() =>
      JSON.stringify({
        stage: 'DONE',
        progressPercent: 100,
        etaSeconds: 0,
        message: 'Concluído: Melodia Sintética',
        sourceUrl: 'https://www.youtube.com/watch?v=a1',
        trackId: 'yt-a1',
        errorMessage: null,
        busy: false,
      }),
    );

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

    fireEvent.click(screen.getByRole('button', { name: 'Baixar' }));
    const shortcutBtn = screen.getByRole('button', { name: 'Adicionar a uma playlist' });
    fireEvent.click(shortcutBtn);
    expect(openAddToPlaylistDialog).toHaveBeenCalledWith('yt-a1');

    // Atualização do motor termina com stage DONE mas trackId null: não exibe o atalho
    bridge.getYoutubeDownloadStatusJson = vi.fn(() =>
      JSON.stringify({
        stage: 'DONE',
        progressPercent: 100,
        etaSeconds: -1,
        message: 'Extrator atualizado.',
        sourceUrl: '',
        trackId: null,
        errorMessage: null,
        busy: false,
      }),
    );
    act(() => {
      (globalThis as unknown as AndroidBridgeGlobalScope).__SLOWCORE_PLAYLIST_UPDATED__?.();
    });
    expect(screen.queryByRole('button', { name: 'Adicionar a uma playlist' })).toBeNull();
  });
});

describe('PlaylistsView · Arquivos do celular (Etapa 12.6)', () => {
  it('aciona seletor nativo fora e dentro da playlist e exibe faixa local sem videoId', () => {
    const localTracks: PersonalPlaylistTrack[] = [
      ...sampleTracks(),
      {
        id: 'local-abc123',
        title: 'Demo Gravada Local',
        author: '',
        durationSeconds: 145,
        sourceUrl: '',
        videoId: '',
        fileName: 'local_abc123.mp3',
        mimeType: 'audio/mpeg',
        sizeBytes: 3_100_000,
        addedAtMs: 5_000,
        audioUrl: 'https://appassets.androidplatform.net/playlist/local_abc123.mp3',
        thumbnailUrl: '',
        audioBitrateKbps: 320,
        contentHash: 'deadbeef1234',
      },
    ];
    const { bridge, setTracks } = createMockPlaylistBridge([
      {
        id: 'favorites',
        name: 'Favoritas',
        color: '#EC4899',
        coverTrackId: '',
        isFavorites: true,
        effect: null,
        trackIds: [],
        createdAtMs: 0,
        updatedAtMs: 0,
      },
      {
        id: 'pl-estudo',
        name: 'Estudo Calmo',
        color: '#06B6D4',
        coverTrackId: '',
        isFavorites: false,
        effect: null,
        trackIds: ['local-abc123'],
        createdAtMs: 100,
        updatedAtMs: 100,
      },
    ]);
    setTracks(localTracks);
    const pickDeviceAudioFiles = vi.fn(() => true);
    bridge.pickDeviceAudioFiles = pickDeviceAudioFiles;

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

    fireEvent.click(screen.getByRole('button', { name: 'Mais ações de playlists' }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Adicionar do celular' }));
    expect(pickDeviceAudioFiles).toHaveBeenLastCalledWith('');

    fireEvent.click(screen.getByRole('button', { name: /^Estudo Calmo/i }));
    expect(screen.getByText(/Demo Gravada Local/)).toBeInTheDocument();
    expect(screen.getByText('Arquivo do celular · 02:25')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Mais ações da playlist' }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Adicionar do celular' }));
    expect(pickDeviceAudioFiles).toHaveBeenLastCalledWith('pl-estudo');
  });
});

describe('PlaylistsView · Rádio desta música (Etapa 13.1)', () => {
  it('exibe botão de rádio em cada música, nos resultados de busca e no mini tocador', () => {
    const { bridge } = createMockPlaylistBridge();
    const onOpenRadio = vi.fn();
    const onOpenCurrentRadio = vi.fn();

    render(
      <PlaylistsView
        bridge={bridge}
        nowPlaying={{ title: 'Melodia Sintética', thumbnailUrl: '' }}
        isPlaying
        hasNext={false}
        activeEffectLabel="Slowed + Reverb · 0.85x"
        onPlayTracks={vi.fn()}
        onAddTrackToQueue={vi.fn()}
        onTogglePlay={vi.fn()}
        onNext={vi.fn()}
        onOpenStudio={vi.fn()}
        onOpenRadio={onOpenRadio}
        onOpenCurrentRadio={onOpenCurrentRadio}
      />,
    );

    const mini = screen.getByLabelText('Tocador em execução');
    fireEvent.click(within(mini).getByRole('button', { name: 'Mais ações do tocador' }));
    fireEvent.click(within(mini).getByRole('button', { name: 'Rádio desta música' }));
    expect(onOpenCurrentRadio).toHaveBeenCalledTimes(1);

    // Busca na tela inicial também traz botão de rádio por faixa
    fireEvent.change(screen.getByLabelText('Buscar músicas ou playlists'), {
      target: { value: 'batida' },
    });
    const results = screen.getByLabelText('Resultados nas músicas');
    fireEvent.click(within(results).getByRole('button', { name: 'Abrir rádio de Batida Noturna' }));
    expect(onOpenRadio).toHaveBeenLastCalledWith(
      expect.objectContaining({ id: 'yt-b2', title: 'Batida Noturna' }),
    );

    // Dentro da playlist aberta também tem rádio por faixa na folha ⋯
    fireEvent.change(screen.getByLabelText('Buscar músicas ou playlists'), {
      target: { value: '' },
    });
    fireEvent.click(screen.getByRole('button', { name: /^Estudo Calmo/i }));
    fireEvent.click(screen.getByRole('button', { name: 'Mais ações de Melodia Sintética' }));
    fireEvent.click(screen.getByRole('button', { name: 'Abrir rádio de Melodia Sintética' }));
    expect(onOpenRadio).toHaveBeenLastCalledWith(
      expect.objectContaining({ id: 'yt-a1', title: 'Melodia Sintética' }),
    );
  });
});

describe('PlaylistsView · Descobrir e Ouvir de novo (Etapa 13.2)', () => {
  it('exibe seção Descobrir com data offline, toque direto, rádio e confirmação ao limpar histórico', () => {
    const { bridge } = createMockPlaylistBridge();
    const nowMs = 1_760_000_000_000;
    const dayMs = 24 * 60 * 60 * 1000;
    const baseTracks = sampleTracks();

    const extraTracks = Array.from({ length: 6 }, (_, idx) => ({
      ...baseTracks[0]!,
      id: `yt-extra-${idx}`,
      title: `Faixa Extra ${idx + 1}`,
      author: 'Autor Demo',
      videoId: `ex${idx}`,
      fileName: `yt_ex${idx}.opus`,
      audioUrl: `https://appassets.androidplatform.net/playlist/yt_ex${idx}.opus`,
    }));

    let snapshot = {
      updatedAtMs: nowMs,
      staleDays: 14,
      totalHistoryCount: 2,
      tracks: [
        {
          track: baseTracks[0]!,
          playCount: 4,
          lastPlayedAtMs: nowMs - 18 * dayMs,
          neverPlayed: false,
        },
        {
          track: baseTracks[1]!,
          playCount: 0,
          lastPlayedAtMs: 0,
          neverPlayed: true,
        },
        ...extraTracks.map((t) => ({
          track: t,
          playCount: 0,
          lastPlayedAtMs: 0,
          neverPlayed: true,
        })),
      ],
    };

    bridge.getListenAgainJson = vi.fn(() => JSON.stringify(snapshot));
    bridge.clearPlayHistory = vi.fn(() => {
      snapshot = {
        ...snapshot,
        totalHistoryCount: 0,
        tracks: [],
      };
      return true;
    });

    const onPlayTracks = vi.fn();
    const onOpenRadio = vi.fn();

    render(
      <PlaylistsView
        bridge={bridge}
        nowPlaying={null}
        isPlaying={false}
        hasNext={false}
        activeEffectLabel="Slowed + Reverb · 0.85x"
        onPlayTracks={onPlayTracks}
        onAddTrackToQueue={vi.fn()}
        onTogglePlay={vi.fn()}
        onNext={vi.fn()}
        onOpenStudio={vi.fn()}
        onOpenRadio={onOpenRadio}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Descobrir' }));
    const discover = screen.getByLabelText('Descobrir — Ouvir de novo');
    expect(
      within(discover).getByText('Músicas da sua biblioteca paradas há mais tempo.'),
    ).toBeInTheDocument();
    expect(within(discover).queryByText(/Atualizado offline/i)).not.toBeInTheDocument();
    expect(within(discover).getByText(/há 18 dias · 4x antes/i)).toBeInTheDocument();
    expect(within(discover).getAllByText(/Nunca tocada/i).length).toBeGreaterThan(0);

    // Mostra 6 inicialmente e permite expandir para ver os demais
    expect(within(discover).getAllByRole('listitem')).toHaveLength(6);
    fireEvent.click(within(discover).getByRole('button', { name: /Ver mais/i }));
    expect(within(discover).getAllByRole('listitem')).toHaveLength(8);

    // Tocar e abrir rádio direto da seção Descobrir
    fireEvent.click(within(discover).getByRole('button', { name: 'Tocar Melodia Sintética' }));
    expect(onPlayTracks).toHaveBeenCalledWith(expect.any(Array), 0);

    fireEvent.click(within(discover).getByRole('button', { name: 'Rádio de Batida Noturna' }));
    expect(onOpenRadio).toHaveBeenCalledWith(
      expect.objectContaining({ id: 'yt-b2', title: 'Batida Noturna' }),
    );

    // Alternar para Playlists oculta Descobrir e buscar lá continua funcionando
    fireEvent.click(screen.getByRole('button', { name: 'Playlists' }));
    expect(screen.queryByLabelText('Descobrir — Ouvir de novo')).not.toBeInTheDocument();
    fireEvent.change(screen.getByLabelText('Buscar músicas ou playlists'), {
      target: { value: 'Melodia' },
    });
    expect(screen.queryByLabelText('Descobrir — Ouvir de novo')).not.toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Buscar músicas ou playlists'), {
      target: { value: '' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Descobrir' }));
    const discoverAgain = screen.getByLabelText('Descobrir — Ouvir de novo');

    // Confirmação antes de limpar histórico
    fireEvent.click(within(discoverAgain).getByRole('button', { name: 'Limpar histórico' }));
    expect(bridge.clearPlayHistory).not.toHaveBeenCalled();

    fireEvent.click(within(discoverAgain).getByRole('button', { name: 'Confirmar limpeza' }));
    expect(bridge.clearPlayHistory).toHaveBeenCalledTimes(1);
    expect(screen.queryByLabelText('Descobrir — Ouvir de novo')).not.toBeInTheDocument();
  });
});

describe('PlaylistsView · Lançamentos por RSS (Etapa 13.3)', () => {
  it('exibe aba Lançamentos com cache offline, aciona atualização automática/manual e abre no YT Music', () => {
    const { bridge } = createMockPlaylistBridge();
    const nowMs = 1_760_000_000_000;
    const baseTracks = sampleTracks();

    bridge.getListenAgainJson = vi.fn(() =>
      JSON.stringify({
        updatedAtMs: nowMs,
        staleDays: 14,
        totalHistoryCount: 1,
        tracks: [
          {
            track: baseTracks[0]!,
            playCount: 2,
            lastPlayedAtMs: nowMs - 20 * 24 * 60 * 60 * 1000,
            neverPlayed: false,
          },
        ],
      }),
    );

    const releaseSnapshot = {
      updatedAtMs: nowMs,
      refreshIntervalHours: 12,
      channelCount: 2,
      refreshing: false,
      items: [
        {
          videoId: 'rel00000001',
          title: 'Faixa Recente do Canal',
          channelId: 'UC_aEa8K-EOJ3D6gOs7HcyNg',
          channelName: 'Canal Áudio',
          publishedAtMs: nowMs - 24 * 60 * 60 * 1000,
          thumbnailUrl: 'https://i.ytimg.com/vi/rel00000001/hqdefault.jpg',
        },
      ],
    };
    bridge.getChannelReleasesJson = vi.fn(() => JSON.stringify(releaseSnapshot));
    bridge.refreshChannelReleases = vi.fn(() => true);

    const onOpenRelease = vi.fn();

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
        onOpenRelease={onOpenRelease}
      />,
    );

    expect(bridge.refreshChannelReleases).toHaveBeenCalledWith(false);

    fireEvent.click(screen.getByRole('button', { name: 'Descobrir' }));
    fireEvent.click(screen.getByRole('button', { name: /Lançamentos/i }));
    const releasesSection = screen.getByLabelText('Descobrir — Lançamentos');
    expect(
      within(releasesSection).getByText('Novidades dos canais das suas músicas.'),
    ).toBeInTheDocument();
    expect(within(releasesSection).queryByText(/Atualizado offline/i)).not.toBeInTheDocument();
    expect(within(releasesSection).getByText('Faixa Recente do Canal')).toBeInTheDocument();
    expect(within(releasesSection).getByText(/Canal Áudio · Ontem/i)).toBeInTheDocument();

    fireEvent.click(within(releasesSection).getByRole('button', { name: 'Atualizar lançamentos' }));
    expect(bridge.refreshChannelReleases).toHaveBeenCalledWith(true);

    fireEvent.click(
      within(releasesSection).getByRole('button', {
        name: 'Ouvir lançamento Faixa Recente do Canal no YT Music',
      }),
    );
    expect(onOpenRelease).toHaveBeenCalledWith(
      expect.objectContaining({
        videoId: 'rel00000001',
        title: 'Faixa Recente do Canal',
      }),
    );
  });
});

describe('PlaylistsView · Rádios guardadas offline (Etapa 13.4 — Plano B)', () => {
  it('exibe rádios guardadas em Descobrir, abre música da fila e remove rádio', () => {
    const { bridge } = createMockPlaylistBridge();
    const nowMs = 1_760_000_000_000;
    let savedRadios = [
      {
        id: 'radio-abc',
        name: 'Rádio · Tema Sintético',
        sourceUrl: 'https://music.youtube.com/watch?v=abc12345678&list=RDAMVMabc12345678',
        savedAtMs: nowMs,
        tracks: [
          {
            title: 'Faixa da Fila 1',
            artist: 'Artista Demo',
            videoId: 'abc12345678',
            thumbnailUrl: 'https://i.ytimg.com/vi/abc12345678/hqdefault.jpg',
            alreadyDownloaded: true,
          },
          {
            title: 'Faixa da Fila 2',
            artist: 'Artista Outro',
            videoId: '',
            thumbnailUrl: '',
            alreadyDownloaded: false,
          },
        ],
      },
    ];

    bridge.getSavedRadiosJson = vi.fn(() => JSON.stringify(savedRadios));
    bridge.removeSavedRadio = vi.fn((radioId: string) => {
      savedRadios = savedRadios.filter((r) => r.id !== radioId);
      return true;
    });

    const onOpenSavedRadioTrack = vi.fn();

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
        onOpenSavedRadioTrack={onOpenSavedRadioTrack}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Descobrir' }));
    const radiosSection = screen.getByLabelText('Descobrir — Rádios guardadas');
    expect(within(radiosSection).getByText('Rádio · Tema Sintético')).toBeInTheDocument();
    expect(within(radiosSection).getByText('Já baixada')).toBeInTheDocument();

    fireEvent.click(within(radiosSection).getByRole('button', { name: 'Tocar da rádio Faixa da Fila 2' }));
    expect(onOpenSavedRadioTrack).toHaveBeenCalledWith(
      expect.objectContaining({
        title: 'Faixa da Fila 2',
        artist: 'Artista Outro',
      }),
    );

    fireEvent.click(within(radiosSection).getByRole('button', { name: 'Remover Rádio · Tema Sintético' }));
    expect(bridge.removeSavedRadio).toHaveBeenCalledWith('radio-abc');
    expect(screen.queryByLabelText('Descobrir — Rádios guardadas')).not.toBeInTheDocument();
  });
});

describe('PlaylistsView · Retrospectiva do mês (Etapa 14.6)', () => {
  it('exibe tempo ouvido, músicas, artistas, efeito favorito, dia recorde, navega meses, limpa histórico e exporta/compartilha PNG', async () => {
    const { bridge } = createMockPlaylistBridge();
    const now = new Date();
    const pad2 = (n: number) => String(n).padStart(2, '0');
    const curMonthKey = `${now.getFullYear()}-${pad2(now.getMonth() + 1)}`;
    const prevDate = new Date(now.getFullYear(), now.getMonth() - 1, 15, 12, 0, 0);
    const prevMonthKey = `${prevDate.getFullYear()}-${pad2(prevDate.getMonth() + 1)}`;
    const startedAtMs = prevDate.getTime();

    let monthlyJson = JSON.stringify({
      version: 1,
      startedAtMs,
      buckets: [
        {
          dateKey: `${curMonthKey}-10`,
          monthKey: curMonthKey,
          trackId: 'yt-a1',
          trackTitle: 'Melodia Sintética',
          trackAuthor: 'Canal Áudio',
          effectId: 'slowed-reverb',
          effectLabel: 'Slowed + Reverb',
          listenedSeconds: 4200,
          playCount: 12,
          updatedAtMs: now.getTime(),
        },
        {
          dateKey: `${curMonthKey}-11`,
          monthKey: curMonthKey,
          trackId: 'yt-b2',
          trackTitle: 'Batida Noturna',
          trackAuthor: 'Estúdio Fictício',
          effectId: 'nightcore',
          effectLabel: 'Nightcore',
          listenedSeconds: 1800,
          playCount: 5,
          updatedAtMs: now.getTime(),
        },
        {
          dateKey: `${prevMonthKey}-18`,
          monthKey: prevMonthKey,
          trackId: 'yt-b2',
          trackTitle: 'Batida Noturna',
          trackAuthor: 'Estúdio Fictício',
          effectId: 'lofi',
          effectLabel: 'Lo-Fi',
          listenedSeconds: 900,
          playCount: 3,
          updatedAtMs: startedAtMs + 86_400_000,
        },
      ],
    });

    const saveImageFile = vi.fn(() => true);
    const shareImageFile = vi.fn(() => true);
    let totalHistoryCount = 2;
    bridge.getListenAgainJson = vi.fn(() =>
      JSON.stringify({
        updatedAtMs: now.getTime(),
        staleDays: 14,
        totalHistoryCount,
        tracks: [],
      }),
    );
    bridge.getMonthlyHistoryJson = vi.fn(() => monthlyJson);
    bridge.saveImageFile = saveImageFile;
    bridge.shareImageFile = shareImageFile;
    bridge.clearPlayHistory = vi.fn(() => {
      totalHistoryCount = 0;
      monthlyJson = JSON.stringify({ version: 1, startedAtMs: 0, buckets: [] });
      return true;
    });

    const fakeCtx = {
      font: '',
      fillStyle: '',
      strokeStyle: '',
      lineWidth: 1,
      createLinearGradient: () => ({ addColorStop: () => undefined }),
      createRadialGradient: () => ({ addColorStop: () => undefined }),
      fillRect: () => undefined,
      beginPath: () => undefined,
      closePath: () => undefined,
      roundRect: () => undefined,
      fill: () => undefined,
      stroke: () => undefined,
      measureText: (txt: string) => ({ width: txt.length * 10 }),
      fillText: () => undefined,
    } as unknown as CanvasRenderingContext2D;

    const getCtxSpy = vi
      .spyOn(HTMLCanvasElement.prototype, 'getContext')
      .mockImplementation(() => fakeCtx);
    const toDataUrlSpy = vi
      .spyOn(HTMLCanvasElement.prototype, 'toDataURL')
      .mockReturnValue('data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==');

    try {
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

      fireEvent.click(screen.getByRole('button', { name: 'Descobrir' }));
      fireEvent.click(screen.getByRole('button', { name: 'Retrospectiva' }));

      const recap = await screen.findByLabelText('Retrospectiva do mês');
      expect(within(recap).getByText('1 h 40 min')).toBeInTheDocument();
      expect(within(recap).getByText('2 música(s)')).toBeInTheDocument();
      expect(within(recap).getByText('Slowed + Reverb')).toBeInTheDocument();
      expect(within(recap).getByText(`10/${curMonthKey.slice(5, 7)}/${curMonthKey.slice(0, 4)}`)).toBeInTheDocument();
      expect(within(recap).getByText(/Contando no aparelho desde/i)).toBeInTheDocument();

      // Exporta e compartilha PNG do mês atual
      fireEvent.click(within(recap).getByRole('button', { name: 'Salvar imagem' }));
      expect(saveImageFile).toHaveBeenCalledWith(
        expect.stringMatching(/^data:image\/png;base64,/),
        `slowcore-retrospectiva-${curMonthKey}.png`,
      );

      await act(async () => {
        fireEvent.click(within(recap).getByRole('button', { name: 'Compartilhar' }));
      });
      expect(shareImageFile).toHaveBeenCalledWith(
        expect.stringMatching(/^data:image\/png;base64,/),
        `slowcore-retrospectiva-${curMonthKey}.png`,
        expect.stringContaining('SlowCore Studio'),
      );

      // Volta para o mês anterior e confere mudança dos dados
      fireEvent.click(within(recap).getByRole('button', { name: 'Mês anterior' }));
      expect(within(recap).getAllByText('15 min').length).toBeGreaterThanOrEqual(1);
      expect(within(recap).getByText('Lo-Fi')).toBeInTheDocument();

      // Limpar histórico zera a retrospectiva e desabilita Salvar/Compartilhar
      fireEvent.click(screen.getByRole('button', { name: 'Limpar histórico' }));
      fireEvent.click(screen.getByRole('button', { name: 'Confirmar limpeza' }));
      expect(within(recap).getByRole('button', { name: 'Salvar imagem' })).toBeDisabled();
      expect(within(recap).getByRole('button', { name: 'Compartilhar' })).toBeDisabled();
    } finally {
      getCtxSpy.mockRestore();
      toDataUrlSpy.mockRestore();
    }
  });
});

describe('PlaylistsView · Topo limpo, chips, menu + e Lista/Capas (Etapa D3.1)', () => {
  it('exibe playlists na tela inicial sem Descobrir/Baixar embutidos e alterna chips com progresso', () => {
    const { bridge } = createMockPlaylistBridge();
    bridge.getListenAgainJson = vi.fn(() =>
      JSON.stringify({
        updatedAtMs: 1_760_000_000_000,
        staleDays: 14,
        totalHistoryCount: 1,
        tracks: [],
      }),
    );
    bridge.getYoutubeDownloadStatusJson = vi.fn(() =>
      JSON.stringify({
        stage: 'DOWNLOADING',
        progressPercent: 42,
        etaSeconds: 5,
        message: 'Baixando faixa...',
        sourceUrl: 'https://youtu.be/demo',
        trackId: null,
        errorMessage: null,
        busy: true,
      }),
    );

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

    expect(screen.getByRole('heading', { name: 'Playlists' })).toBeInTheDocument();
    expect(screen.queryByText(/Playlists Offline/i)).not.toBeInTheDocument();
    expect(screen.getByText('Todas as músicas')).toBeInTheDocument();
    expect(screen.getByText('Estudo Calmo')).toBeInTheDocument();
    expect(screen.queryByLabelText(/Descobrir —/i)).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Link do vídeo do YouTube')).not.toBeInTheDocument();

    const downloadChip = screen.getByRole('button', { name: /Baixar/i });
    expect(within(downloadChip).getByText('42%')).toBeInTheDocument();

    fireEvent.click(downloadChip);
    expect(screen.getByLabelText('Link do vídeo do YouTube')).toBeInTheDocument();
    expect(
      screen.getByText('Cole um link do YouTube ou YT Music para salvar na sua biblioteca.'),
    ).toBeInTheDocument();
    expect(screen.queryByText(/Opus/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/160 kbps/i)).not.toBeInTheDocument();
    expect(screen.queryByText('Todas as músicas')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Descobrir' }));
    expect(screen.getByLabelText('Descobrir — Ouvir de novo')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Playlists' }));
    expect(screen.getByText('Todas as músicas')).toBeInTheDocument();
  });

  it('abre menu +, fecha com Escape e aciona Nova playlist, Celular e Backup', async () => {
    const { bridge } = createMockPlaylistBridge();
    bridge.pickDeviceAudioFiles = vi.fn(() => true);
    bridge.exportBackupToDownloads = vi.fn(() => JSON.stringify({ ok: true }));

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

    const plusBtn = screen.getByRole('button', { name: 'Mais ações de playlists' });
    fireEvent.click(plusBtn);
    expect(screen.getByRole('menu', { name: 'Ações de playlists' })).toBeInTheDocument();

    fireEvent.keyDown(document, { key: 'Escape' });
    expect(screen.queryByRole('menu', { name: 'Ações de playlists' })).not.toBeInTheDocument();

    fireEvent.click(plusBtn);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Adicionar do celular' }));
    expect(bridge.pickDeviceAudioFiles).toHaveBeenCalledWith('');
    expect(screen.queryByRole('menu', { name: 'Ações de playlists' })).not.toBeInTheDocument();

    fireEvent.click(plusBtn);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Backup' }));
    expect(
      await screen.findByRole('region', { name: 'Backup e restauração' }),
    ).toBeInTheDocument();

    fireEvent.click(plusBtn);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Nova playlist' }));
    expect(screen.getByLabelText('Nome da playlist')).toBeInTheDocument();
  });

  it('alterna entre Lista e Capas, persiste no localStorage e remove Timer duplicado', () => {
    window.localStorage.removeItem('slowcore.playlists.viewMode');
    const { bridge } = createMockPlaylistBridge();
    const onPlayTracks = vi.fn();

    try {
      const { unmount } = render(
        <PlaylistsView
          hideHeader
          bridge={bridge}
          nowPlaying={null}
          isPlaying={false}
          hasNext={false}
          activeEffectLabel="Slowed + Reverb · 0.85x"
          sleepTimer={{
            mode: 'off',
            active: false,
            remainingMs: 0,
            totalDurationMs: 0,
            fadeStarted: false,
            updatedAtMs: 0,
          }}
          onStartSleepMinutes={vi.fn()}
          onStartSleepEndOfTrack={vi.fn()}
          onCancelSleepTimer={vi.fn()}
          onPlayTracks={onPlayTracks}
          onAddTrackToQueue={vi.fn()}
          onTogglePlay={vi.fn()}
          onNext={vi.fn()}
          onOpenStudio={vi.fn()}
        />,
      );

      // hideHeader oculta o <header> interno e o Timer duplicado não é renderizado
      expect(screen.queryByRole('heading', { name: 'Playlists' })).not.toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /Timer/i })).not.toBeInTheDocument();

      const gridSection = screen.getByLabelText('Coleções de playlists');
      expect(gridSection).toHaveAttribute('data-view-mode', 'list');

      fireEvent.click(screen.getByRole('button', { name: 'Ver como capas' }));
      expect(gridSection).toHaveAttribute('data-view-mode', 'grid');
      expect(window.localStorage.getItem('slowcore.playlists.viewMode')).toBe('grid');
      expect(gridSection.querySelector('.aspect-square.w-full')).not.toBeNull();

      fireEvent.click(screen.getByRole('button', { name: 'Tocar Estudo Calmo' }));
      expect(onPlayTracks).toHaveBeenCalledTimes(1);

      // Novo render restaura modo 'grid' salvo no localStorage
      unmount();
      render(
        <PlaylistsView
          hideHeader
          bridge={bridge}
          nowPlaying={null}
          isPlaying={false}
          hasNext={false}
          activeEffectLabel="Slowed + Reverb · 0.85x"
          onPlayTracks={onPlayTracks}
          onAddTrackToQueue={vi.fn()}
          onTogglePlay={vi.fn()}
          onNext={vi.fn()}
          onOpenStudio={vi.fn()}
        />,
      );
      expect(screen.getByLabelText('Coleções de playlists')).toHaveAttribute(
        'data-view-mode',
        'grid',
      );
      expect(screen.getByRole('button', { name: 'Ver como lista' })).toBeInTheDocument();
    } finally {
      window.localStorage.removeItem('slowcore.playlists.viewMode');
    }
  });
});

describe('PlaylistsView · Topo da playlist Opção A (Etapa D4.1)', () => {
  it('exibe capa grande, duração total, pílula de efeito, menu ⋯ e busca recolhível', () => {
    const { bridge } = createMockPlaylistBridge();
    bridge.pickDeviceAudioFiles = vi.fn(() => true);

    render(
      <PlaylistsView
        hideHeader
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

    fireEvent.click(screen.getByRole('button', { name: /^Estudo Calmo/i }));

    // Capa grande + duração total (190s + 210s = 400s -> 7 min) + pílula do efeito
    expect(document.querySelector('.aspect-square.w-full')).not.toBeNull();
    expect(screen.getByText('2 músicas · 7 min')).toBeInTheDocument();
    expect(
      screen.getByRole('button', { name: 'Alterar efeito' }),
    ).toHaveTextContent('Slowed + Reverb + Chuva');
    expect(screen.getByRole('button', { name: 'Aleatório' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Tocar' })).toBeInTheDocument();

    // Ações secundárias ficam no menu ⋯ e não soltas na barra
    expect(screen.queryByRole('button', { name: 'Adicionar músicas' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Organizar' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Editar' })).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Buscar nesta playlist')).not.toBeInTheDocument();

    const menuBtn = screen.getByRole('button', { name: 'Mais ações da playlist' });
    fireEvent.click(menuBtn);
    const menu = screen.getByRole('menu', { name: 'Ações da playlist' });
    expect(within(menu).getByRole('menuitem', { name: 'Adicionar músicas' })).toBeInTheDocument();
    expect(within(menu).getByRole('menuitem', { name: 'Adicionar do celular' })).toBeInTheDocument();
    expect(within(menu).getByRole('menuitem', { name: 'Organizar' })).toBeInTheDocument();
    expect(within(menu).getByRole('menuitem', { name: 'Editar' })).toBeInTheDocument();

    // Fecha com Escape
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(screen.queryByRole('menu', { name: 'Ações da playlist' })).not.toBeInTheDocument();

    // Ativar Organizar mostra pílula Concluir no topo e fecha ao tocar nela
    fireEvent.click(menuBtn);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Organizar' }));
    const doneBtn = screen.getByRole('button', { name: 'Concluir' });
    expect(screen.getByRole('button', { name: 'Descer Melodia Sintética' })).toBeInTheDocument();
    fireEvent.click(doneBtn);
    expect(screen.queryByRole('button', { name: 'Descer Melodia Sintética' })).not.toBeInTheDocument();

    // Busca recolhível filtra faixas e fechar limpa o filtro
    fireEvent.click(screen.getByRole('button', { name: 'Abrir busca na playlist' }));
    fireEvent.change(screen.getByLabelText('Buscar nesta playlist'), {
      target: { value: 'batida' },
    });
    expect(screen.queryByText(/Melodia Sintética/)).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Fechar busca na playlist' }));
    expect(screen.queryByLabelText('Buscar nesta playlist')).not.toBeInTheDocument();
    expect(screen.getByText(/Melodia Sintética/)).toBeInTheDocument();
  });
});

describe('PlaylistsView · Linhas limpas e folha ⋯ por música (Etapa D4.2)', () => {
  it('remove textos técnicos/botões soltos das linhas e abre folha de ações por faixa', () => {
    const { bridge } = createMockPlaylistBridge();
    const onAddTrackToQueue = vi.fn();

    render(
      <PlaylistsView
        hideHeader
        bridge={bridge}
        nowPlaying={null}
        isPlaying={false}
        hasNext={false}
        activeEffectLabel="Slowed + Reverb · 0.85x"
        onPlayTracks={vi.fn()}
        onAddTrackToQueue={onAddTrackToQueue}
        onTogglePlay={vi.fn()}
        onNext={vi.fn()}
        onOpenStudio={vi.fn()}
        onOpenRadio={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: /^Estudo Calmo/i }));
    const list = screen.getByLabelText('Faixas da playlist');

    // Título sem numeração, artista sem "Canal:", duração e sem OPUS/kbps/MB nem botões soltos
    expect(within(list).getByText('Melodia Sintética')).toBeInTheDocument();
    expect(within(list).queryByText(/1\. Melodia Sintética/)).not.toBeInTheDocument();
    expect(within(list).getByText('Canal Áudio · 03:10')).toBeInTheDocument();
    expect(within(list).queryByText(/Canal:/)).not.toBeInTheDocument();
    expect(within(list).queryByText(/OPUS|kbps|MB/i)).not.toBeInTheDocument();
    expect(within(list).queryByRole('button', { name: 'Fila' })).not.toBeInTheDocument();

    // Abrir folha ⋯ de Batida Noturna e fechar com Escape
    fireEvent.click(screen.getByRole('button', { name: 'Mais ações de Batida Noturna' }));
    expect(
      screen.getByRole('dialog', { name: 'Ações para Batida Noturna' }),
    ).toBeInTheDocument();
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(
      screen.queryByRole('dialog', { name: 'Ações para Batida Noturna' }),
    ).not.toBeInTheDocument();

    // Adicionar à fila pela folha
    fireEvent.click(screen.getByRole('button', { name: 'Mais ações de Batida Noturna' }));
    fireEvent.click(screen.getByRole('button', { name: 'Adicionar Batida Noturna à fila' }));
    expect(onAddTrackToQueue).toHaveBeenCalledWith(
      expect.objectContaining({ id: 'yt-b2', title: 'Batida Noturna' }),
    );
    expect(
      screen.queryByRole('dialog', { name: 'Ações para Batida Noturna' }),
    ).not.toBeInTheDocument();

    // Tirar da playlist pela folha
    fireEvent.click(screen.getByRole('button', { name: 'Mais ações de Batida Noturna' }));
    fireEvent.click(screen.getByRole('button', { name: 'Tirar Batida Noturna da playlist' }));
    expect(bridge.setPlaylistTracks).toHaveBeenLastCalledWith(
      'pl-estudo',
      JSON.stringify(['yt-a1']),
    );
  });

  it('substitui o botão ⋯ por Subir e Descer durante o modo Organizar', () => {
    const { bridge } = createMockPlaylistBridge();
    render(
      <PlaylistsView
        hideHeader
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

    fireEvent.click(screen.getByRole('button', { name: /^Estudo Calmo/i }));
    expect(screen.getByRole('button', { name: 'Mais ações de Melodia Sintética' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Mais ações da playlist' }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Organizar' }));
    expect(screen.queryByRole('button', { name: 'Mais ações de Melodia Sintética' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Subir Melodia Sintética' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Descer Melodia Sintética' })).toBeEnabled();
  });
});
