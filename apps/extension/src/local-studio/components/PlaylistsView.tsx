import type { CustomPreset } from '@slowcore/audio-presets';
import {
  ArrowDownToLine,
  ArrowLeft,
  ChevronDown,
  ChevronUp,
  Heart,
  Library,
  ListMusic,
  Music,
  Pencil,
  Play,
  Plus,
  Radio,
  Search,
  Shuffle,
  SlidersHorizontal,
  Smartphone,
  Trash2,
  X,
} from 'lucide-react';
import { lazy, memo, useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import {
  DEFAULT_PLAYLIST_COLOR,
  DEFAULT_YOUTUBE_ACCOUNT_STATUS,
  EMPTY_CHANNEL_RELEASES_SNAPSHOT,
  EMPTY_LISTEN_AGAIN_SNAPSHOT,
  EMPTY_MONTHLY_HISTORY_SNAPSHOT,
  FAVORITES_PLAYLIST_COLOR,
  FAVORITES_PLAYLIST_ID,
  IDLE_YOUTUBE_DOWNLOAD_STATUS,
  PLAYLIST_MAX_NAME_LENGTH,
  PLAYLIST_PALETTE_COLORS,
  getAndroidBridge,
  parseChannelReleasesJson,
  parseListenAgainJson,
  parseMonthlyHistoryJson,
  parsePersonalPlaylistJson,
  parsePlaylistsJson,
  parseSavedRadiosJson,
  parseYouTubeAccountStatusJson,
  parseYoutubeDownloadStatusJson,
  type AndroidBridgeGlobalScope,
  type ChannelReleaseItem,
  type ChannelReleasesSnapshot,
  type ListenAgainSnapshot,
  type MonthlyHistorySnapshot,
  type PersonalPlaylistTrack,
  type PlaylistEffectConfig,
  type SavePlaylistPayload,
  type SavedRadioQueue,
  type SavedRadioTrack,
  type SlowCoreAndroidBridge,
  type UserPlaylistCollection,
  type YouTubeAccountStatus,
  type YoutubeDownloadStatus,
} from '../../android/androidBridge';
import { DiscoverSection } from './DiscoverSection';
import {
  PlaylistDownloadBox,
  TrackThumbnail,
  formatTrackDuration,
  formatTrackFormatLabel,
  formatTrackSizeMb,
  normalizePlaylistSearch,
  resolveTrackCoverUrl,
} from './PlaylistDownloadBox';
import {
  PlaylistEffectPicker,
  formatPlaylistEffectBadge,
} from './PlaylistEffectPicker';
import { LazyPanelBoundary } from './LazyPanelBoundary';
import {
  PlaylistMiniPlayer,
  type MiniPlayerTrackInfo,
} from './PlaylistMiniPlayer';
import { SleepTimerControl } from './SleepTimerControl';
import type { SleepTimerState } from '../sleepTimer';

const LazyPlaylistTrackPickerModal = lazy(() =>
  import('./PlaylistTrackPickerModal').then((m) => ({
    default: m.PlaylistTrackPickerModal,
  })),
);

export interface PlayPlaylistTracksOptions {
  readonly shuffle?: boolean;
  readonly effect?: PlaylistEffectConfig | null;
}

export interface PlaylistsViewProps {
  readonly busy?: boolean;
  readonly bridge?: SlowCoreAndroidBridge | null;
  readonly customPresets?: readonly CustomPreset[];
  readonly nowPlaying: MiniPlayerTrackInfo | null;
  readonly isPlaying: boolean;
  readonly hasNext: boolean;
  readonly activeEffectLabel: string;
  readonly isShuffled?: boolean;
  readonly canShuffle?: boolean;
  onPlayTracks(
    tracks: readonly PersonalPlaylistTrack[],
    startIndex: number,
    options?: PlayPlaylistTracksOptions,
  ): void;
  onAddTrackToQueue(track: PersonalPlaylistTrack): void;
  onTogglePlay(): void;
  onNext(): void;
  onOpenStudio(): void;
  onToggleShuffle?(): void;
  onOpenRadio?(track: PersonalPlaylistTrack): void;
  onOpenCurrentRadio?(): void;
  onOpenRelease?(release: ChannelReleaseItem): void;
  onOpenSavedRadioTrack?(track: SavedRadioTrack): void;
  readonly sleepTimer?: SleepTimerState;
  onStartSleepMinutes?(minutes: number): void;
  onStartSleepEndOfTrack?(): void;
  onCancelSleepTimer?(): void;
}

type OpenedCollection = { readonly kind: 'all' } | { readonly kind: 'playlist'; readonly id: string };

function PlaylistCover({
  tracks,
  coverTrackId,
  tracksById,
  color,
  isFavorites = false,
  isAll = false,
}: {
  readonly tracks: readonly PersonalPlaylistTrack[];
  readonly coverTrackId?: string;
  readonly tracksById: ReadonlyMap<string, PersonalPlaylistTrack>;
  readonly color: string;
  readonly isFavorites?: boolean;
  readonly isAll?: boolean;
}) {
  const explicitUrl = coverTrackId
    ? (() => {
        const chosen = tracksById.get(coverTrackId);
        return chosen ? resolveTrackCoverUrl(chosen) : '';
      })()
    : '';

  const collageUrls = useMemo(() => {
    if (explicitUrl) return [explicitUrl];
    const urls: string[] = [];
    for (const track of tracks) {
      const url = resolveTrackCoverUrl(track);
      if (url && !urls.includes(url)) {
        urls.push(url);
        if (urls.length >= 4) break;
      }
    }
    return urls;
  }, [explicitUrl, tracks]);

  if (collageUrls.length === 1) {
    return (
      <img
        src={collageUrls[0]}
        alt=""
        loading="lazy"
        className="h-14 w-14 shrink-0 rounded-xl border border-studio-border object-cover bg-studio-bg"
      />
    );
  }

  if (collageUrls.length > 1) {
    return (
      <div className="grid h-14 w-14 shrink-0 grid-cols-2 grid-rows-2 overflow-hidden rounded-xl border border-studio-border bg-studio-bg">
        {[0, 1, 2, 3].map((slot) => {
          const url = collageUrls[slot];
          return url ? (
            <img key={slot} src={url} alt="" loading="lazy" className="h-full w-full object-cover" />
          ) : (
            <div key={slot} style={{ backgroundColor: `${color}24` }} />
          );
        })}
      </div>
    );
  }

  return (
    <div
      className="flex h-14 w-14 shrink-0 items-center justify-center rounded-xl border"
      style={{
        backgroundColor: `${color}22`,
        borderColor: `${color}66`,
        color,
      }}
    >
      {isFavorites ? (
        <Heart className="h-6 w-6" aria-hidden="true" />
      ) : isAll ? (
        <Library className="h-6 w-6" aria-hidden="true" />
      ) : (
        <ListMusic className="h-6 w-6" aria-hidden="true" />
      )}
    </div>
  );
}

function PlaylistsViewComponent({
  busy = false,
  bridge,
  customPresets = [],
  nowPlaying,
  isPlaying,
  hasNext,
  activeEffectLabel,
  isShuffled = false,
  canShuffle = false,
  onPlayTracks,
  onAddTrackToQueue,
  onTogglePlay,
  onNext,
  onOpenStudio,
  onToggleShuffle,
  onOpenRadio,
  onOpenCurrentRadio,
  onOpenRelease,
  onOpenSavedRadioTrack,
  sleepTimer,
  onStartSleepMinutes,
  onStartSleepEndOfTrack,
  onCancelSleepTimer,
}: PlaylistsViewProps) {
  const androidBridge = bridge === undefined ? getAndroidBridge() : bridge;

  const [tracks, setTracks] = useState<PersonalPlaylistTrack[]>(() =>
    androidBridge?.getPersonalPlaylistJson
      ? parsePersonalPlaylistJson(androidBridge.getPersonalPlaylistJson())
      : [],
  );
  const [playlists, setPlaylists] = useState<UserPlaylistCollection[]>(() =>
    androidBridge?.getPlaylistsJson
      ? parsePlaylistsJson(androidBridge.getPlaylistsJson())
      : [],
  );
  const [status, setStatus] = useState<YoutubeDownloadStatus>(() =>
    androidBridge?.getYoutubeDownloadStatusJson
      ? parseYoutubeDownloadStatusJson(androidBridge.getYoutubeDownloadStatusJson())
      : IDLE_YOUTUBE_DOWNLOAD_STATUS,
  );
  const [accountStatus, setAccountStatus] = useState<YouTubeAccountStatus>(() =>
    androidBridge?.getYouTubeAccountStatusJson
      ? parseYouTubeAccountStatusJson(androidBridge.getYouTubeAccountStatusJson())
      : DEFAULT_YOUTUBE_ACCOUNT_STATUS,
  );
  const [listenAgain, setListenAgain] = useState<ListenAgainSnapshot>(() =>
    androidBridge?.getListenAgainJson
      ? parseListenAgainJson(androidBridge.getListenAgainJson())
      : EMPTY_LISTEN_AGAIN_SNAPSHOT,
  );
  const [releases, setReleases] = useState<ChannelReleasesSnapshot>(() =>
    androidBridge?.getChannelReleasesJson
      ? parseChannelReleasesJson(androidBridge.getChannelReleasesJson())
      : EMPTY_CHANNEL_RELEASES_SNAPSHOT,
  );
  const [savedRadios, setSavedRadios] = useState<SavedRadioQueue[]>(() =>
    androidBridge?.getSavedRadiosJson
      ? parseSavedRadiosJson(androidBridge.getSavedRadiosJson())
      : [],
  );
  const [monthlyHistory, setMonthlyHistory] = useState<MonthlyHistorySnapshot>(() =>
    androidBridge?.getMonthlyHistoryJson
      ? parseMonthlyHistoryJson(androidBridge.getMonthlyHistoryJson())
      : EMPTY_MONTHLY_HISTORY_SNAPSHOT,
  );

  const [searchQuery, setSearchQuery] = useState('');
  const [opened, setOpened] = useState<OpenedCollection | null>(null);
  const [editorMode, setEditorMode] = useState<{
    readonly open: boolean;
    readonly editing: UserPlaylistCollection | null;
  }>({ open: false, editing: null });

  const [draftName, setDraftName] = useState('');
  const [draftColor, setDraftColor] = useState(DEFAULT_PLAYLIST_COLOR);
  const [draftCoverTrackId, setDraftCoverTrackId] = useState('');
  const [draftEffect, setDraftEffect] = useState<PlaylistEffectConfig | null>(null);
  const [draftError, setDraftError] = useState<string | null>(null);
  const [confirmDeletePlaylist, setConfirmDeletePlaylist] = useState(false);
  const [confirmDeleteTrackId, setConfirmDeleteTrackId] = useState<string | null>(null);
  const [detailSearchQuery, setDetailSearchQuery] = useState('');
  const [organizing, setOrganizing] = useState(false);
  const [trackPickerOpen, setTrackPickerOpen] = useState(false);
  const [effectPanelOpen, setEffectPanelOpen] = useState(false);

  const refreshFromBridge = useCallback(() => {
    if (!androidBridge) return;
    if (androidBridge.getPersonalPlaylistJson) {
      setTracks(parsePersonalPlaylistJson(androidBridge.getPersonalPlaylistJson()));
    }
    if (androidBridge.getPlaylistsJson) {
      setPlaylists(parsePlaylistsJson(androidBridge.getPlaylistsJson()));
    }
    if (androidBridge.getYoutubeDownloadStatusJson) {
      setStatus(parseYoutubeDownloadStatusJson(androidBridge.getYoutubeDownloadStatusJson()));
    }
    if (androidBridge.getYouTubeAccountStatusJson) {
      setAccountStatus(parseYouTubeAccountStatusJson(androidBridge.getYouTubeAccountStatusJson()));
    }
    if (androidBridge.getListenAgainJson) {
      setListenAgain(parseListenAgainJson(androidBridge.getListenAgainJson()));
    }
    if (androidBridge.getChannelReleasesJson) {
      setReleases(parseChannelReleasesJson(androidBridge.getChannelReleasesJson()));
    }
    if (androidBridge.getSavedRadiosJson) {
      setSavedRadios(parseSavedRadiosJson(androidBridge.getSavedRadiosJson()));
    }
    if (androidBridge.getMonthlyHistoryJson) {
      setMonthlyHistory(parseMonthlyHistoryJson(androidBridge.getMonthlyHistoryJson()));
    }
  }, [androidBridge]);

  useEffect(() => {
    androidBridge?.refreshChannelReleases?.(false);
  }, [androidBridge]);

  useEffect(() => {
    if (!androidBridge) return undefined;
    refreshFromBridge();

    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    const prevHook = scope.__SLOWCORE_PLAYLIST_UPDATED__;
    const listener = () => {
      refreshFromBridge();
      prevHook?.();
    };
    scope.__SLOWCORE_PLAYLIST_UPDATED__ = listener;
    document.addEventListener('visibilitychange', refreshFromBridge);

    return () => {
      document.removeEventListener('visibilitychange', refreshFromBridge);
      if (scope.__SLOWCORE_PLAYLIST_UPDATED__ === listener) {
        if (prevHook) {
          scope.__SLOWCORE_PLAYLIST_UPDATED__ = prevHook;
        } else {
          delete scope.__SLOWCORE_PLAYLIST_UPDATED__;
        }
      }
    };
  }, [androidBridge, refreshFromBridge]);

  const tracksById = useMemo(
    () => new Map(tracks.map((track) => [track.id, track])),
    [tracks],
  );

  const resolvePlaylistTracks = useCallback(
    (playlist: UserPlaylistCollection): PersonalPlaylistTrack[] =>
      playlist.trackIds
        .map((id) => tracksById.get(id))
        .filter((item): item is PersonalPlaylistTrack => item !== undefined),
    [tracksById],
  );

  const favoritesPlaylist = useMemo<UserPlaylistCollection>(() => {
    const found = playlists.find((p) => p.id === FAVORITES_PLAYLIST_ID || p.isFavorites);
    return (
      found ?? {
        id: FAVORITES_PLAYLIST_ID,
        name: 'Favoritas',
        color: FAVORITES_PLAYLIST_COLOR,
        coverTrackId: '',
        isFavorites: true,
        effect: null,
        trackIds: [],
        createdAtMs: 0,
        updatedAtMs: 0,
      }
    );
  }, [playlists]);

  const customPlaylists = useMemo(
    () => playlists.filter((p) => p.id !== FAVORITES_PLAYLIST_ID && !p.isFavorites),
    [playlists],
  );

  const normalizedQuery = normalizePlaylistSearch(searchQuery);

  const filteredTracks = useMemo(() => {
    if (!normalizedQuery) return tracks;
    return tracks.filter((t) => {
      const hay = normalizePlaylistSearch(`${t.title} ${t.author}`);
      return hay.includes(normalizedQuery);
    });
  }, [tracks, normalizedQuery]);

  const filteredCustomPlaylists = useMemo(() => {
    if (!normalizedQuery) return customPlaylists;
    return customPlaylists.filter((playlist) => {
      if (normalizePlaylistSearch(playlist.name).includes(normalizedQuery)) {
        return true;
      }
      return resolvePlaylistTracks(playlist).some((t) =>
        normalizePlaylistSearch(`${t.title} ${t.author}`).includes(normalizedQuery),
      );
    });
  }, [customPlaylists, normalizedQuery, resolvePlaylistTracks]);

  const tracksWithCover = useMemo(
    () => tracks.filter((t) => resolveTrackCoverUrl(t).length > 0),
    [tracks],
  );

  const favoritesIdSet = useMemo(
    () => new Set(favoritesPlaylist.trackIds),
    [favoritesPlaylist.trackIds],
  );

  function openCollection(next: OpenedCollection | null) {
    setOpened(next);
    setConfirmDeleteTrackId(null);
    setDetailSearchQuery('');
    setOrganizing(false);
    setTrackPickerOpen(false);
    setEffectPanelOpen(false);
  }

  function openCreateEditor() {
    setDraftName('');
    setDraftColor(DEFAULT_PLAYLIST_COLOR);
    setDraftCoverTrackId('');
    setDraftEffect(null);
    setDraftError(null);
    setConfirmDeletePlaylist(false);
    setEditorMode({ open: true, editing: null });
  }

  function openEditEditor(playlist: UserPlaylistCollection) {
    setDraftName(playlist.name);
    setDraftColor(playlist.color);
    setDraftCoverTrackId(playlist.coverTrackId);
    setDraftEffect(playlist.effect);
    setDraftError(null);
    setConfirmDeletePlaylist(false);
    setEditorMode({ open: true, editing: playlist });
  }

  function handleSavePlaylist(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const cleanName = draftName.trim().replace(/\s+/g, ' ').slice(0, PLAYLIST_MAX_NAME_LENGTH);
    if (!cleanName) {
      setDraftError('Digite um nome para a playlist.');
      return;
    }
    const payload: SavePlaylistPayload = {
      id: editorMode.editing?.id ?? null,
      name: cleanName,
      color: draftColor,
      coverTrackId: draftCoverTrackId,
      effect: draftEffect,
    };
    const savedId = androidBridge?.savePlaylist?.(JSON.stringify(payload));
    if (!savedId) {
      setDraftError('Não foi possível salvar a playlist agora.');
      return;
    }
    setEditorMode({ open: false, editing: null });
    refreshFromBridge();
  }

  function handleClearPlayHistory(): boolean {
    const cleared = androidBridge?.clearPlayHistory?.() ?? false;
    if (cleared) {
      refreshFromBridge();
    }
    return cleared;
  }

  function handleRefreshReleases(force: boolean): boolean {
    const triggered = androidBridge?.refreshChannelReleases?.(force) ?? false;
    refreshFromBridge();
    return triggered;
  }

  function handleRemoveSavedRadio(radioId: string): boolean {
    const removed = androidBridge?.removeSavedRadio?.(radioId) ?? false;
    if (removed) {
      refreshFromBridge();
    }
    return removed;
  }

  const releasesSupported = typeof androidBridge?.getChannelReleasesJson === 'function';
  const listenAgainSupported = typeof androidBridge?.getListenAgainJson === 'function';
  const savedRadiosSupported = typeof androidBridge?.getSavedRadiosJson === 'function';
  const recapSupported = typeof androidBridge?.getMonthlyHistoryJson === 'function';
  const showDiscoverSection =
    normalizedQuery.length === 0 &&
    ((listenAgainSupported &&
      (listenAgain.tracks.length > 0 || listenAgain.totalHistoryCount > 0)) ||
      (releasesSupported && (tracks.length > 0 || releases.items.length > 0)) ||
      (savedRadiosSupported && savedRadios.length > 0) ||
      (recapSupported &&
        (monthlyHistory.buckets.length > 0 ||
          monthlyHistory.startedAtMs > 0 ||
          tracks.length > 0)));

  function handleConfirmDeletePlaylist() {
    const editing = editorMode.editing;
    if (!editing || editing.isFavorites) return;
    if (androidBridge?.deletePlaylist?.(editing.id)) {
      setEditorMode({ open: false, editing: null });
      setConfirmDeletePlaylist(false);
      if (opened?.kind === 'playlist' && opened.id === editing.id) {
        openCollection(null);
      }
      refreshFromBridge();
    }
  }

  function handleRemoveFromPlaylist(playlist: UserPlaylistCollection, trackId: string) {
    const nextIds = playlist.trackIds.filter((id) => id !== trackId);
    androidBridge?.setPlaylistTracks?.(playlist.id, JSON.stringify(nextIds));
    refreshFromBridge();
  }

  function handleAddTracksToPlaylist(
    playlist: UserPlaylistCollection,
    selectedTrackIds: readonly string[],
  ) {
    if (selectedTrackIds.length === 0) {
      setTrackPickerOpen(false);
      return;
    }
    const existing = new Set(playlist.trackIds);
    const nextIds = [...playlist.trackIds];
    for (const id of selectedTrackIds) {
      if (!existing.has(id)) {
        existing.add(id);
        nextIds.push(id);
      }
    }
    androidBridge?.setPlaylistTracks?.(playlist.id, JSON.stringify(nextIds));
    setTrackPickerOpen(false);
    refreshFromBridge();
  }

  function handleMoveTrackInPlaylist(
    playlist: UserPlaylistCollection,
    resolvedTracks: readonly PersonalPlaylistTrack[],
    index: number,
    direction: -1 | 1,
  ) {
    const target = index + direction;
    if (index < 0 || index >= resolvedTracks.length || target < 0 || target >= resolvedTracks.length) {
      return;
    }
    const reorderedIds = resolvedTracks.map((track) => track.id);
    const movingId = reorderedIds[index]!;
    reorderedIds[index] = reorderedIds[target]!;
    reorderedIds[target] = movingId;
    androidBridge?.setPlaylistTracks?.(playlist.id, JSON.stringify(reorderedIds));
    refreshFromBridge();
  }

  function handleToggleFavorite(trackId: string) {
    const nextIds = favoritesIdSet.has(trackId)
      ? favoritesPlaylist.trackIds.filter((id) => id !== trackId)
      : [...favoritesPlaylist.trackIds, trackId];
    androidBridge?.setPlaylistTracks?.(FAVORITES_PLAYLIST_ID, JSON.stringify(nextIds));
    refreshFromBridge();
  }

  function handleUpdatePlaylistEffect(
    playlist: UserPlaylistCollection,
    nextEffect: PlaylistEffectConfig | null,
  ) {
    const payload: SavePlaylistPayload = {
      id: playlist.id,
      name: playlist.name,
      color: playlist.color,
      coverTrackId: playlist.coverTrackId,
      effect: nextEffect,
    };
    androidBridge?.savePlaylist?.(JSON.stringify(payload));
    refreshFromBridge();
  }

  function handleConfirmDeleteDeviceTrack(trackId: string) {
    androidBridge?.removePersonalPlaylistTrack?.(trackId);
    setConfirmDeleteTrackId(null);
    refreshFromBridge();
  }

  const activeOpenedPlaylist =
    opened?.kind === 'playlist'
      ? playlists.find((p) => p.id === opened.id) ??
        (opened.id === FAVORITES_PLAYLIST_ID ? favoritesPlaylist : null)
      : null;

  const fullDetailTracks = useMemo(() => {
    if (!opened) return [];
    if (opened.kind === 'all') return tracks;
    return activeOpenedPlaylist ? resolvePlaylistTracks(activeOpenedPlaylist) : [];
  }, [opened, tracks, activeOpenedPlaylist, resolvePlaylistTracks]);

  const normalizedDetailQuery = normalizePlaylistSearch(detailSearchQuery);
  const activeDetailTracks = useMemo(() => {
    if (!normalizedDetailQuery) return fullDetailTracks;
    return fullDetailTracks.filter((t) =>
      normalizePlaylistSearch(`${t.title} ${t.author}`).includes(normalizedDetailQuery),
    );
  }, [fullDetailTracks, normalizedDetailQuery]);

  if (!androidBridge) {
    return null;
  }

  return (
    <div className="min-h-screen bg-studio-bg text-gray-100">
      <header className="border-b border-studio-border bg-studio-card/90">
        <div className="mx-auto flex max-w-5xl flex-wrap items-center justify-between gap-3 px-4 py-4 sm:px-6">
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-violet-500/20 text-violet-300 ring-1 ring-violet-500/40">
              <ListMusic className="h-5 w-5" aria-hidden="true" />
            </div>
            <div>
              <h1 className="text-base font-semibold tracking-tight text-gray-100 sm:text-lg">
                Playlists Offline
              </h1>
              <p className="text-xs text-gray-400">
                Suas músicas salvas no aparelho e coleções personalizadas.
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {!opened && androidBridge.pickDeviceAudioFiles && (
              <button
                type="button"
                onClick={() => androidBridge.pickDeviceAudioFiles?.('')}
                className="inline-flex min-h-[44px] items-center gap-2 rounded-xl border border-studio-border bg-studio-bg px-3.5 text-sm font-medium text-gray-100 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
              >
                <Smartphone className="h-4 w-4 text-violet-300" aria-hidden="true" />
                <span>Adicionar do celular</span>
              </button>
            )}
            <button
              type="button"
              onClick={openCreateEditor}
              className="inline-flex min-h-[44px] items-center gap-2 rounded-xl bg-violet-600 px-4 text-sm font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
            >
              <Plus className="h-4 w-4" aria-hidden="true" />
              <span>Nova playlist</span>
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-5xl space-y-5 px-4 py-5 sm:px-6">
        {editorMode.open && (
          <section
            aria-labelledby="playlist-editor-title"
            className="space-y-4 rounded-2xl border border-violet-500/50 bg-studio-card p-4 sm:p-5"
          >
            <div className="flex items-center justify-between gap-2">
              <h2 id="playlist-editor-title" className="text-sm font-semibold text-gray-100 sm:text-base">
                {editorMode.editing ? `Editar ${editorMode.editing.name}` : 'Nova playlist'}
              </h2>
              <button
                type="button"
                onClick={() => setEditorMode({ open: false, editing: null })}
                aria-label="Fechar edição da playlist"
                className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-300 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
              >
                <X className="h-4 w-4" aria-hidden="true" />
              </button>
            </div>

            <form onSubmit={handleSavePlaylist} className="space-y-4">
              <div>
                <label htmlFor="playlist-name-input" className="mb-1.5 block text-xs font-medium text-gray-300">
                  Nome da playlist
                </label>
                <input
                  id="playlist-name-input"
                  type="text"
                  maxLength={PLAYLIST_MAX_NAME_LENGTH}
                  value={draftName}
                  onChange={(e) => {
                    setDraftName(e.target.value);
                    if (draftError) setDraftError(null);
                  }}
                  placeholder="Ex.: Treino, Madrugada, Favoritas..."
                  className="min-h-[44px] w-full rounded-xl border border-studio-border bg-studio-bg px-3 text-sm text-gray-100 placeholder:text-gray-500 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
                />
              </div>

              <div>
                <p className="mb-1.5 text-xs font-medium text-gray-300">Cor do cartão</p>
                <div className="flex flex-wrap gap-2" role="group" aria-label="Cor da playlist">
                  {PLAYLIST_PALETTE_COLORS.map((hex) => {
                    const selected = draftColor.toUpperCase() === hex.toUpperCase();
                    return (
                      <button
                        key={hex}
                        type="button"
                        aria-label={`Cor ${hex}`}
                        aria-pressed={selected}
                        onClick={() => setDraftColor(hex)}
                        className={`h-11 w-11 rounded-xl border-2 transition focus:outline-none focus-visible:ring-2 focus-visible:ring-white ${
                          selected ? 'scale-105 border-white' : 'border-transparent opacity-80 hover:opacity-100'
                        }`}
                        style={{ backgroundColor: hex }}
                      />
                    );
                  })}
                </div>
              </div>

              <div>
                <p className="mb-1.5 text-xs font-medium text-gray-300">Capa</p>
                <div className="flex flex-wrap gap-2" role="group" aria-label="Capa da playlist">
                  <button
                    type="button"
                    aria-pressed={draftCoverTrackId === ''}
                    onClick={() => setDraftCoverTrackId('')}
                    className={`min-h-[44px] rounded-xl border px-3 text-xs font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                      draftCoverTrackId === ''
                        ? 'border-violet-400 bg-violet-500/20 text-violet-100'
                        : 'border-studio-border bg-studio-bg text-gray-300 hover:border-violet-500/50'
                    }`}
                  >
                    Automática (músicas)
                  </button>

                  {tracksWithCover.map((track) => {
                    const selected = draftCoverTrackId === track.id;
                    return (
                      <button
                        key={track.id}
                        type="button"
                        aria-label={`Usar capa de ${track.title}`}
                        aria-pressed={selected}
                        onClick={() => setDraftCoverTrackId(track.id)}
                        className={`inline-flex min-h-[44px] items-center gap-2 rounded-xl border px-2 py-1 text-xs transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                          selected
                            ? 'border-violet-400 bg-violet-500/20 text-violet-100'
                            : 'border-studio-border bg-studio-bg text-gray-300 hover:border-violet-500/50'
                        }`}
                      >
                        <TrackThumbnail track={track} sizeClassName="h-8 w-8" />
                        <span className="max-w-[120px] truncate">{track.title}</span>
                      </button>
                    );
                  })}
                </div>
              </div>

              <PlaylistEffectPicker
                value={draftEffect}
                customPresets={customPresets}
                onChange={setDraftEffect}
              />

              {draftError && (
                <p role="alert" className="text-xs text-rose-300">
                  {draftError}
                </p>
              )}

              <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
                {editorMode.editing && !editorMode.editing.isFavorites ? (
                  confirmDeletePlaylist ? (
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-xs text-rose-200">
                        Apagar só a playlist? As músicas continuam no aparelho.
                      </span>
                      <button
                        type="button"
                        onClick={handleConfirmDeletePlaylist}
                        className="min-h-[44px] rounded-xl bg-rose-600 px-3 text-xs font-semibold text-white hover:bg-rose-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-400"
                      >
                        Confirmar exclusão
                      </button>
                      <button
                        type="button"
                        onClick={() => setConfirmDeletePlaylist(false)}
                        className="min-h-[44px] rounded-xl border border-studio-border px-3 text-xs text-gray-300 hover:text-white"
                      >
                        Cancelar
                      </button>
                    </div>
                  ) : (
                    <button
                      type="button"
                      onClick={() => setConfirmDeletePlaylist(true)}
                      className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border border-rose-500/40 bg-rose-500/10 px-3 text-xs font-semibold text-rose-200 hover:bg-rose-500/20 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-400"
                    >
                      <Trash2 className="h-4 w-4" aria-hidden="true" />
                      <span>Excluir playlist</span>
                    </button>
                  )
                ) : (
                  <span />
                )}

                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => setEditorMode({ open: false, editing: null })}
                    className="min-h-[44px] rounded-xl border border-studio-border px-4 text-xs font-medium text-gray-300 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                  >
                    Cancelar
                  </button>
                  <button
                    type="submit"
                    className="min-h-[44px] rounded-xl bg-violet-600 px-4 text-xs font-semibold text-white hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                  >
                    Salvar playlist
                  </button>
                </div>
              </div>
            </form>
          </section>
        )}

        {opened === null ? (
          <>
            {showDiscoverSection && (
              <DiscoverSection
                snapshot={listenAgain}
                releases={releases}
                releasesSupported={releasesSupported}
                savedRadios={savedRadios}
                savedRadiosSupported={savedRadiosSupported}
                monthlyHistory={monthlyHistory}
                recapSupported={recapSupported}
                allTracks={tracks}
                androidBridge={androidBridge}
                busy={busy}
                onPlayTrack={onPlayTracks}
                onOpenRadio={onOpenRadio}
                onClearHistory={handleClearPlayHistory}
                onOpenRelease={onOpenRelease}
                onRefreshReleases={handleRefreshReleases}
                onOpenSavedRadioTrack={onOpenSavedRadioTrack}
                onRemoveSavedRadio={handleRemoveSavedRadio}
              />
            )}

            <section className="rounded-2xl border border-studio-border bg-studio-card p-4 sm:p-5">
              <PlaylistDownloadBox
                bridge={androidBridge}
                status={status}
                accountStatus={accountStatus}
                onRefresh={refreshFromBridge}
              />
            </section>

            <div className="relative">
              <Search
                className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-gray-400"
                aria-hidden="true"
              />
              <input
                type="search"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                aria-label="Buscar músicas ou playlists"
                placeholder="Buscar músicas, canais ou playlists..."
                className="min-h-[44px] w-full rounded-xl border border-studio-border bg-studio-card pl-10 pr-3 text-sm text-gray-100 placeholder:text-gray-500 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
              />
            </div>

            <section aria-label="Coleções de playlists" className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              {/* Todas as músicas */}
              <article className="flex items-center justify-between gap-3 rounded-2xl border border-studio-border bg-studio-card p-3.5">
                <button
                  type="button"
                  onClick={() => openCollection({ kind: 'all' })}
                  className="flex min-h-[56px] min-w-0 flex-1 items-center gap-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                >
                  <PlaylistCover
                    tracks={tracks}
                    tracksById={tracksById}
                    color={DEFAULT_PLAYLIST_COLOR}
                    isAll
                  />
                  <div className="min-w-0 flex-1">
                    <h2 className="truncate text-sm font-semibold text-gray-100">
                      Todas as músicas
                    </h2>
                    <p className="text-xs text-gray-400">
                      {tracks.length} {tracks.length === 1 ? 'música' : 'músicas'} no aparelho
                    </p>
                  </div>
                </button>

                <button
                  type="button"
                  disabled={busy || tracks.length === 0}
                  onClick={() => onPlayTracks(tracks, 0)}
                  aria-label="Tocar Todas as músicas"
                  className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-violet-600 text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-35"
                >
                  <Play className="h-4 w-4" aria-hidden="true" />
                </button>
              </article>

              {/* Favoritas (fixa, não pode apagar) */}
              {(() => {
                const favTracks = resolvePlaylistTracks(favoritesPlaylist);
                const favEffect = formatPlaylistEffectBadge(favoritesPlaylist.effect, customPresets);
                return (
                  <article className="flex items-center justify-between gap-2 rounded-2xl border border-studio-border bg-studio-card p-3.5">
                    <button
                      type="button"
                      onClick={() => openCollection({ kind: 'playlist', id: favoritesPlaylist.id })}
                      className="flex min-h-[56px] min-w-0 flex-1 items-center gap-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                    >
                      <PlaylistCover
                        tracks={favTracks}
                        coverTrackId={favoritesPlaylist.coverTrackId}
                        tracksById={tracksById}
                        color={favoritesPlaylist.color}
                        isFavorites
                      />
                      <div className="min-w-0 flex-1">
                        <h2 className="truncate text-sm font-semibold text-gray-100">
                          {favoritesPlaylist.name}
                        </h2>
                        <p className="text-xs text-gray-400">
                          {favTracks.length} {favTracks.length === 1 ? 'música' : 'músicas'}
                        </p>
                        {favEffect && (
                          <span className="mt-1 inline-block rounded-full bg-violet-500/20 px-2 py-0.5 text-[10px] font-semibold text-violet-200">
                            {favEffect}
                          </span>
                        )}
                      </div>
                    </button>

                    <div className="flex shrink-0 items-center gap-1.5">
                      <button
                        type="button"
                        onClick={() => openEditEditor(favoritesPlaylist)}
                        aria-label={`Editar ${favoritesPlaylist.name}`}
                        className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-300 hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                      >
                        <Pencil className="h-4 w-4" aria-hidden="true" />
                      </button>
                      <button
                        type="button"
                        disabled={busy || favTracks.length === 0}
                        onClick={() =>
                          onPlayTracks(favTracks, 0, { effect: favoritesPlaylist.effect })
                        }
                        aria-label={`Tocar ${favoritesPlaylist.name}`}
                        className="inline-flex h-11 w-11 items-center justify-center rounded-xl bg-violet-600 text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-35"
                      >
                        <Play className="h-4 w-4" aria-hidden="true" />
                      </button>
                    </div>
                  </article>
                );
              })()}

              {/* Playlists criadas pelo usuário */}
              {filteredCustomPlaylists.map((playlist) => {
                const plTracks = resolvePlaylistTracks(playlist);
                const effectBadge = formatPlaylistEffectBadge(playlist.effect, customPresets);
                return (
                  <article
                    key={playlist.id}
                    className="flex items-center justify-between gap-2 rounded-2xl border border-studio-border bg-studio-card p-3.5"
                    style={{ borderColor: `${playlist.color}55` }}
                  >
                    <button
                      type="button"
                      onClick={() => openCollection({ kind: 'playlist', id: playlist.id })}
                      className="flex min-h-[56px] min-w-0 flex-1 items-center gap-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                    >
                      <PlaylistCover
                        tracks={plTracks}
                        coverTrackId={playlist.coverTrackId}
                        tracksById={tracksById}
                        color={playlist.color}
                      />
                      <div className="min-w-0 flex-1">
                        <h2 className="truncate text-sm font-semibold text-gray-100">
                          {playlist.name}
                        </h2>
                        <p className="text-xs text-gray-400">
                          {plTracks.length} {plTracks.length === 1 ? 'música' : 'músicas'}
                        </p>
                        {effectBadge && (
                          <span className="mt-1 inline-block rounded-full bg-violet-500/20 px-2 py-0.5 text-[10px] font-semibold text-violet-200">
                            {effectBadge}
                          </span>
                        )}
                      </div>
                    </button>

                    <div className="flex shrink-0 items-center gap-1.5">
                      <button
                        type="button"
                        onClick={() => openEditEditor(playlist)}
                        aria-label={`Editar ${playlist.name}`}
                        className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-300 hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                      >
                        <Pencil className="h-4 w-4" aria-hidden="true" />
                      </button>
                      <button
                        type="button"
                        disabled={busy || plTracks.length === 0}
                        onClick={() => onPlayTracks(plTracks, 0, { effect: playlist.effect })}
                        aria-label={`Tocar ${playlist.name}`}
                        className="inline-flex h-11 w-11 items-center justify-center rounded-xl bg-violet-600 text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-35"
                      >
                        <Play className="h-4 w-4" aria-hidden="true" />
                      </button>
                    </div>
                  </article>
                );
              })}
            </section>

            {normalizedQuery.length > 0 && (
              <section
                aria-label="Resultados nas músicas"
                className="space-y-2.5 rounded-2xl border border-studio-border bg-studio-card p-4"
              >
                <h2 className="text-xs font-semibold uppercase tracking-wider text-gray-400">
                  Músicas encontradas ({filteredTracks.length})
                </h2>
                {filteredTracks.length === 0 ? (
                  <p className="text-xs text-gray-500">
                    Nenhuma música encontrada para "{searchQuery.trim()}".
                  </p>
                ) : (
                  <ol className="space-y-1.5">
                    {filteredTracks.map((track, idx) => {
                      const isFav = favoritesIdSet.has(track.id);
                      return (
                        <li
                          key={track.id}
                          className="flex items-center justify-between gap-2 rounded-xl border border-studio-border/60 bg-studio-bg/60 px-2 py-1.5"
                        >
                          <button
                            type="button"
                            disabled={busy}
                            onClick={() => onPlayTracks(filteredTracks, idx)}
                            className="flex min-h-[48px] min-w-0 flex-1 items-center gap-2.5 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                          >
                            <TrackThumbnail track={track} sizeClassName="h-10 w-10" />
                            <div className="min-w-0 flex-1">
                              <p className="truncate text-xs font-semibold text-gray-100">
                                {track.title}
                              </p>
                              <p className="truncate text-[11px] text-gray-400">
                                {track.author || (track.videoId ? 'YouTube' : 'Arquivo do celular')}
                              </p>
                            </div>
                          </button>
                          <div className="flex shrink-0 items-center gap-1">
                            <button
                              type="button"
                              onClick={() => handleToggleFavorite(track.id)}
                              aria-pressed={isFav}
                              aria-label={
                                isFav
                                  ? `Remover ${track.title} de Favoritas`
                                  : `Adicionar ${track.title} a Favoritas`
                              }
                              className={`inline-flex h-11 w-11 items-center justify-center rounded-xl border transition focus:outline-none focus-visible:ring-2 focus-visible:ring-pink-400 ${
                                isFav
                                  ? 'border-pink-400/60 bg-pink-500/15 text-pink-300'
                                  : 'border-studio-border bg-studio-card text-gray-400 hover:border-pink-400/50 hover:text-pink-200'
                              }`}
                            >
                              <Heart
                                className={`h-4 w-4 ${isFav ? 'fill-current' : ''}`}
                                aria-hidden="true"
                              />
                            </button>
                            {onOpenRadio && (
                              <button
                                type="button"
                                onClick={() => onOpenRadio(track)}
                                aria-label={`Abrir rádio de ${track.title}`}
                                title="Rádio desta música"
                                className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-card text-gray-300 hover:border-cyan-400/60 hover:text-cyan-200 focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400"
                              >
                                <Radio className="h-4 w-4" aria-hidden="true" />
                              </button>
                            )}
                            <button
                              type="button"
                              disabled={busy}
                              onClick={() => onAddTrackToQueue(track)}
                              aria-label={`Adicionar ${track.title} à fila`}
                              className="inline-flex min-h-[44px] shrink-0 items-center gap-1 rounded-xl border border-studio-border bg-studio-card px-3 text-xs text-gray-200 hover:border-violet-500/60"
                            >
                              <Plus className="h-3.5 w-3.5" aria-hidden="true" />
                              <span>Fila</span>
                            </button>
                          </div>
                        </li>
                      );
                    })}
                  </ol>
                )}
              </section>
            )}
          </>
        ) : (
          <section className="space-y-4 rounded-2xl border border-studio-border bg-studio-card p-4 sm:p-5">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="flex min-w-0 items-center gap-2.5">
                <button
                  type="button"
                  onClick={() => openCollection(null)}
                  aria-label="Voltar para todas as playlists"
                  className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-200 hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                >
                  <ArrowLeft className="h-4 w-4" aria-hidden="true" />
                </button>
                <div className="min-w-0">
                  <h2 className="truncate text-base font-semibold text-gray-100">
                    {opened.kind === 'all'
                      ? 'Todas as músicas'
                      : activeOpenedPlaylist?.name ?? 'Playlist'}
                  </h2>
                  <p className="text-xs text-gray-400">
                    {fullDetailTracks.length}{' '}
                    {fullDetailTracks.length === 1 ? 'música' : 'músicas'}
                  </p>
                </div>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                {androidBridge.pickDeviceAudioFiles && (
                  <button
                    type="button"
                    onClick={() =>
                      androidBridge.pickDeviceAudioFiles?.(activeOpenedPlaylist?.id ?? '')
                    }
                    className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border border-studio-border bg-studio-bg px-3 text-xs font-medium text-gray-200 hover:border-violet-500/60 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                  >
                    <Smartphone className="h-3.5 w-3.5 text-violet-300" aria-hidden="true" />
                    <span>Adicionar do celular</span>
                  </button>
                )}
                {activeOpenedPlaylist && (
                  <>
                    <button
                      type="button"
                      onClick={() => setTrackPickerOpen((prev) => !prev)}
                      aria-expanded={trackPickerOpen}
                      className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border border-studio-border bg-studio-bg px-3 text-xs font-medium text-gray-200 hover:border-violet-500/60 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                    >
                      <Plus className="h-3.5 w-3.5" aria-hidden="true" />
                      <span>Adicionar músicas</span>
                    </button>
                    {fullDetailTracks.length > 1 && (
                      <button
                        type="button"
                        disabled={normalizedDetailQuery.length > 0}
                        onClick={() => setOrganizing((prev) => !prev)}
                        aria-pressed={organizing}
                        className={`inline-flex min-h-[44px] items-center rounded-xl border px-3 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-40 ${
                          organizing
                            ? 'border-violet-400 bg-violet-500/20 text-violet-100'
                            : 'border-studio-border bg-studio-bg text-gray-200 hover:border-violet-500/60'
                        }`}
                      >
                        {organizing ? 'Concluir' : 'Organizar'}
                      </button>
                    )}
                    <button
                      type="button"
                      onClick={() => openEditEditor(activeOpenedPlaylist)}
                      className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border border-studio-border bg-studio-bg px-3 text-xs font-medium text-gray-200 hover:border-violet-500/60 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                    >
                      <Pencil className="h-3.5 w-3.5" aria-hidden="true" />
                      <span>Editar</span>
                    </button>
                  </>
                )}
                <button
                  type="button"
                  disabled={busy || activeDetailTracks.length === 0}
                  onClick={() =>
                    onPlayTracks(activeDetailTracks, 0, {
                      shuffle: true,
                      effect: activeOpenedPlaylist?.effect ?? null,
                    })
                  }
                  className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border border-violet-500/50 bg-violet-500/15 px-3.5 text-xs font-semibold text-violet-100 hover:bg-violet-500/25 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-45"
                >
                  <Shuffle className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Aleatório</span>
                </button>
                <button
                  type="button"
                  disabled={busy || activeDetailTracks.length === 0}
                  onClick={() =>
                    onPlayTracks(activeDetailTracks, 0, {
                      shuffle: false,
                      effect: activeOpenedPlaylist?.effect ?? null,
                    })
                  }
                  className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl bg-violet-600 px-4 text-xs font-semibold text-white hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-45"
                >
                  <Play className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Tocar</span>
                </button>
              </div>
            </div>

            {activeOpenedPlaylist && (
              <div className="space-y-3 rounded-xl border border-studio-border/80 bg-studio-bg/60 p-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="min-w-0">
                    <p className="text-[11px] font-medium uppercase tracking-wider text-gray-400">
                      Efeito da playlist
                    </p>
                    <p className="truncate text-xs font-semibold text-violet-200">
                      {formatPlaylistEffectBadge(activeOpenedPlaylist.effect, customPresets) ??
                        'Usar efeito atual do estúdio'}
                    </p>
                  </div>
                  <button
                    type="button"
                    aria-expanded={effectPanelOpen}
                    onClick={() => setEffectPanelOpen((prev) => !prev)}
                    className="inline-flex min-h-[40px] items-center gap-1.5 rounded-xl border border-studio-border bg-studio-card px-3 text-xs font-medium text-gray-200 hover:border-violet-500/60 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                  >
                    <SlidersHorizontal className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>{effectPanelOpen ? 'Fechar efeito' : 'Alterar efeito'}</span>
                  </button>
                </div>

                {effectPanelOpen && (
                  <PlaylistEffectPicker
                    value={activeOpenedPlaylist.effect}
                    customPresets={customPresets}
                    onChange={(nextEffect) =>
                      handleUpdatePlaylistEffect(activeOpenedPlaylist, nextEffect)
                    }
                  />
                )}
              </div>
            )}

            {trackPickerOpen && activeOpenedPlaylist && (
              <LazyPanelBoundary label="seletor de músicas">
                <LazyPlaylistTrackPickerModal
                  playlistName={activeOpenedPlaylist.name}
                  allTracks={tracks}
                  existingTrackIds={activeOpenedPlaylist.trackIds}
                  onConfirm={(selectedIds) =>
                    handleAddTracksToPlaylist(activeOpenedPlaylist, selectedIds)
                  }
                  onClose={() => setTrackPickerOpen(false)}
                />
              </LazyPanelBoundary>
            )}

            <div className="relative">
              <Search
                className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-gray-400"
                aria-hidden="true"
              />
              <input
                type="search"
                value={detailSearchQuery}
                onChange={(e) => {
                  const val = e.target.value;
                  setDetailSearchQuery(val);
                  if (val.trim()) setOrganizing(false);
                }}
                aria-label="Buscar nesta playlist"
                placeholder="Buscar música ou canal nesta playlist..."
                className="min-h-[44px] w-full rounded-xl border border-studio-border bg-studio-bg pl-10 pr-3 text-sm text-gray-100 placeholder:text-gray-500 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
              />
            </div>

            {activeDetailTracks.length === 0 ? (
              <div className="flex flex-col items-center gap-2 rounded-xl border border-dashed border-studio-border py-8 text-center">
                <Music className="h-6 w-6 text-gray-500" aria-hidden="true" />
                <p className="text-xs text-gray-400">
                  {fullDetailTracks.length === 0
                    ? opened.kind === 'all'
                      ? 'Nenhuma música salva no aparelho ainda.'
                      : 'Esta playlist ainda não tem músicas.'
                    : `Nenhuma música encontrada para "${detailSearchQuery.trim()}".`}
                </p>
              </div>
            ) : (
              <ol className="space-y-2" aria-label="Faixas da playlist">
                {activeDetailTracks.map((track, index) => {
                  const isFav = favoritesIdSet.has(track.id);
                  const sizeText = formatTrackSizeMb(track.sizeBytes);
                  const channelLabel = track.author
                    ? track.videoId
                      ? `Canal: ${track.author}`
                      : track.author
                    : track.videoId
                      ? 'YouTube'
                      : 'Arquivo do celular';
                  const formatLabel = formatTrackFormatLabel(track.fileName);
                  const bitrateLabel =
                    track.audioBitrateKbps > 0
                      ? `${track.audioBitrateKbps} kbps${track.audioBitrateKbps >= 200 ? ' ★' : ''}`
                      : null;
                  const meta = [
                    formatLabel,
                    bitrateLabel,
                    formatTrackDuration(track.durationSeconds),
                    sizeText || null,
                  ].filter(Boolean);

                  return (
                    <li
                      key={track.id}
                      className="space-y-2 rounded-xl border border-studio-border/60 bg-studio-bg/60 p-2"
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() =>
                            onPlayTracks(activeDetailTracks, index, {
                              shuffle: false,
                              effect: activeOpenedPlaylist?.effect ?? null,
                            })
                          }
                          className="flex min-h-[52px] min-w-[55%] flex-1 basis-0 items-center gap-2.5 rounded-lg px-1.5 py-1 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-50"
                        >
                          <TrackThumbnail track={track} />
                          <div className="min-w-0 flex-1">
                            <p className="truncate text-xs font-semibold text-gray-100">
                              {index + 1}. {track.title}
                            </p>
                            <p className="truncate text-[11px] font-medium text-violet-200/90">
                              {channelLabel}
                            </p>
                            <p className="truncate text-[11px] text-gray-400">
                              {meta.join(' · ')}
                            </p>
                          </div>
                        </button>

                        <div className="flex shrink-0 flex-wrap items-center gap-1.5">
                          <button
                            type="button"
                            onClick={() => handleToggleFavorite(track.id)}
                            aria-pressed={isFav}
                            aria-label={
                              isFav
                                ? `Remover ${track.title} de Favoritas`
                                : `Adicionar ${track.title} a Favoritas`
                            }
                            className={`inline-flex h-11 w-11 items-center justify-center rounded-xl border transition focus:outline-none focus-visible:ring-2 focus-visible:ring-pink-400 ${
                              isFav
                                ? 'border-pink-400/60 bg-pink-500/15 text-pink-300'
                                : 'border-studio-border bg-studio-card text-gray-400 hover:border-pink-400/50 hover:text-pink-200'
                            }`}
                          >
                            <Heart
                              className={`h-4 w-4 ${isFav ? 'fill-current' : ''}`}
                              aria-hidden="true"
                            />
                          </button>

                          {organizing && activeOpenedPlaylist && normalizedDetailQuery.length === 0 && (
                            <>
                              <button
                                type="button"
                                disabled={index === 0 || busy}
                                onClick={() =>
                                  handleMoveTrackInPlaylist(
                                    activeOpenedPlaylist,
                                    fullDetailTracks,
                                    index,
                                    -1,
                                  )
                                }
                                aria-label={`Subir ${track.title}`}
                                className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 disabled:opacity-35"
                              >
                                <ChevronUp className="h-4 w-4" aria-hidden="true" />
                              </button>
                              <button
                                type="button"
                                disabled={index === fullDetailTracks.length - 1 || busy}
                                onClick={() =>
                                  handleMoveTrackInPlaylist(
                                    activeOpenedPlaylist,
                                    fullDetailTracks,
                                    index,
                                    1,
                                  )
                                }
                                aria-label={`Descer ${track.title}`}
                                className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 disabled:opacity-35"
                              >
                                <ChevronDown className="h-4 w-4" aria-hidden="true" />
                              </button>
                            </>
                          )}

                          {onOpenRadio && (
                            <button
                              type="button"
                              onClick={() => onOpenRadio(track)}
                              aria-label={`Abrir rádio de ${track.title}`}
                              title="Rádio desta música"
                              className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-card text-gray-300 hover:border-cyan-400/60 hover:text-cyan-200 focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400"
                            >
                              <Radio className="h-4 w-4" aria-hidden="true" />
                            </button>
                          )}

                          <button
                            type="button"
                            disabled={busy}
                            onClick={() => onAddTrackToQueue(track)}
                            aria-label={`Adicionar ${track.title} à fila`}
                            className="inline-flex min-h-[44px] items-center gap-1 rounded-xl border border-studio-border bg-studio-card px-2.5 text-xs text-gray-200 hover:border-violet-500/60"
                          >
                            <Plus className="h-3.5 w-3.5" aria-hidden="true" />
                            <span>Fila</span>
                          </button>

                          {opened.kind === 'all' ? (
                            <>
                              {androidBridge.exportPersonalPlaylistTrackToDownloads && (
                                <button
                                  type="button"
                                  onClick={() =>
                                    androidBridge.exportPersonalPlaylistTrackToDownloads?.(track.id)
                                  }
                                  aria-label={`Salvar ${track.title} em Downloads`}
                                  className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-card text-gray-300 hover:border-violet-500/60 hover:text-white"
                                >
                                  <ArrowDownToLine className="h-4 w-4" aria-hidden="true" />
                                </button>
                              )}
                              <button
                                type="button"
                                onClick={() => setConfirmDeleteTrackId(track.id)}
                                aria-label={`Excluir ${track.title} do aparelho`}
                                className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-card text-gray-300 hover:border-rose-500/60 hover:text-rose-200"
                              >
                                <Trash2 className="h-4 w-4" aria-hidden="true" />
                              </button>
                            </>
                          ) : (
                            activeOpenedPlaylist && (
                              <button
                                type="button"
                                onClick={() =>
                                  handleRemoveFromPlaylist(activeOpenedPlaylist, track.id)
                                }
                                aria-label={`Tirar ${track.title} da playlist`}
                                className="inline-flex min-h-[44px] items-center rounded-xl border border-studio-border bg-studio-card px-2.5 text-xs text-gray-300 hover:border-rose-500/60 hover:text-rose-200"
                              >
                                Tirar
                              </button>
                            )
                          )}
                        </div>
                      </div>

                      {opened.kind === 'all' && confirmDeleteTrackId === track.id && (
                        <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-100">
                          <span>
                            Excluir do aparelho apaga o arquivo e tira de todas as playlists.
                          </span>
                          <div className="flex items-center gap-2">
                            <button
                              type="button"
                              onClick={() => setConfirmDeleteTrackId(null)}
                              className="min-h-[40px] rounded-lg border border-studio-border px-2.5 text-gray-200 hover:text-white"
                            >
                              Cancelar
                            </button>
                            <button
                              type="button"
                              onClick={() => handleConfirmDeleteDeviceTrack(track.id)}
                              className="min-h-[40px] rounded-lg bg-rose-600 px-3 font-semibold text-white hover:bg-rose-500"
                            >
                              Confirmar exclusão
                            </button>
                          </div>
                        </div>
                      )}
                    </li>
                  );
                })}
              </ol>
            )}
          </section>
        )}

        {sleepTimer && onStartSleepMinutes && onStartSleepEndOfTrack && onCancelSleepTimer && (
          <div className="pt-1">
            <SleepTimerControl
              compact
              state={sleepTimer}
              onStartMinutes={onStartSleepMinutes}
              onStartEndOfTrack={onStartSleepEndOfTrack}
              onCancel={onCancelSleepTimer}
            />
          </div>
        )}

        <PlaylistMiniPlayer
          track={nowPlaying}
          isPlaying={isPlaying}
          hasNext={hasNext}
          effectLabel={activeEffectLabel}
          isShuffled={isShuffled}
          canShuffle={canShuffle}
          onTogglePlay={onTogglePlay}
          onNext={onNext}
          onOpenStudio={onOpenStudio}
          onToggleShuffle={onToggleShuffle}
          onOpenRadio={onOpenCurrentRadio}
        />
      </main>
    </div>
  );
}

export const PlaylistsView = memo(PlaylistsViewComponent);
