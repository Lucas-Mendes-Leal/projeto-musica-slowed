import type { CustomPreset } from '@slowcore/audio-presets';
import {
  Archive,
  ArrowDownToLine,
  ArrowLeft,
  ChevronDown,
  ChevronUp,
  Heart,
  LayoutGrid,
  List,
  ListMusic,
  MoreHorizontal,
  Music,
  Pencil,
  Play,
  Plus,
  Radio,
  Search,
  Shuffle,
  Smartphone,
  Sparkles,
  Trash2,
  X,
} from 'lucide-react';
import { lazy, memo, useCallback, useEffect, useMemo, useState } from 'react';
import {
  DEFAULT_PLAYLIST_COLOR,
  DEFAULT_YOUTUBE_ACCOUNT_STATUS,
  EMPTY_CHANNEL_RELEASES_SNAPSHOT,
  EMPTY_LISTEN_AGAIN_SNAPSHOT,
  EMPTY_MONTHLY_HISTORY_SNAPSHOT,
  FAVORITES_PLAYLIST_COLOR,
  FAVORITES_PLAYLIST_ID,
  IDLE_YOUTUBE_DOWNLOAD_STATUS,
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
  type BackupRestoreResult,
  type BackupStudioPreferences,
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
  normalizePlaylistSearch,
  resolveTrackCoverUrl,
} from './PlaylistDownloadBox';
import { PlaylistCover } from './PlaylistCover';
import {
  PlaylistEffectPicker,
  formatPlaylistEffectBadge,
} from './PlaylistEffectPicker';
import { PlaylistFormModal } from './PlaylistFormModal';
import { BottomSheet } from './BottomSheet';
import { LazyPanelBoundary } from './LazyPanelBoundary';
import {
  PlaylistMiniPlayer,
  type MiniPlayerTrackInfo,
} from './PlaylistMiniPlayer';
import type { SleepTimerState } from '../sleepTimer';
import type { PlayerProgressStore } from '../playerProgressStore';
import { EmptyState } from './EmptyState';

const LazyPlaylistTrackPickerModal = lazy(() =>
  import('./PlaylistTrackPickerModal').then((m) => ({
    default: m.PlaylistTrackPickerModal,
  })),
);

const LazyBackupPanel = lazy(() =>
  import('./BackupPanel').then((m) => ({
    default: m.BackupPanel,
  })),
);

export interface PlayPlaylistTracksOptions {
  readonly shuffle?: boolean;
  readonly effect?: PlaylistEffectConfig | null;
}

export interface PlaylistsViewProps {
  readonly busy?: boolean;
  readonly hideHeader?: boolean;
  readonly bridge?: SlowCoreAndroidBridge | null;
  readonly customPresets?: readonly CustomPreset[];
  readonly nowPlaying: MiniPlayerTrackInfo | null;
  readonly isPlaying: boolean;
  readonly hasNext: boolean;
  readonly activeEffectLabel: string;
  readonly isShuffled?: boolean;
  readonly canShuffle?: boolean;
  readonly progressStore?: PlayerProgressStore | null;
  readonly durationSeconds?: number;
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
  readonly studioPreferences?: BackupStudioPreferences;
  onStartSleepMinutes?(minutes: number): void;
  onStartSleepEndOfTrack?(): void;
  onCancelSleepTimer?(): void;
  onBackupRestored?(result: BackupRestoreResult): void;
}

type OpenedCollection = { readonly kind: 'all' } | { readonly kind: 'playlist'; readonly id: string };
type LibrarySectionTab = 'playlists' | 'discover' | 'download';
type PlaylistsViewMode = 'list' | 'grid';

const VIEW_MODE_STORAGE_KEY = 'slowcore.playlists.viewMode';

function readStoredViewMode(): PlaylistsViewMode {
  try {
    return window.localStorage.getItem(VIEW_MODE_STORAGE_KEY) === 'grid' ? 'grid' : 'list';
  } catch {
    return 'list';
  }
}

function formatTrackArtistLabel(track: PersonalPlaylistTrack): string {
  return track.author || (track.videoId ? 'YouTube' : 'Arquivo do celular');
}

function formatPlaylistTotalDuration(tracks: readonly PersonalPlaylistTrack[]): string {
  let totalSeconds = 0;
  for (const track of tracks) {
    if (Number.isFinite(track.durationSeconds) && track.durationSeconds > 0) {
      totalSeconds += track.durationSeconds;
    }
  }
  if (totalSeconds <= 0) return '';
  if (totalSeconds < 3600) {
    return `${Math.max(1, Math.round(totalSeconds / 60))} min`;
  }
  let hours = Math.floor(totalSeconds / 3600);
  let mins = Math.round((totalSeconds % 3600) / 60);
  if (mins === 60) {
    hours += 1;
    mins = 0;
  }
  return mins > 0 ? `${hours} h ${mins} min` : `${hours} h`;
}

function PlaylistsViewComponent({
  busy = false,
  hideHeader = false,
  bridge,
  customPresets = [],
  nowPlaying,
  isPlaying,
  hasNext,
  activeEffectLabel,
  isShuffled = false,
  canShuffle = false,
  progressStore = null,
  durationSeconds = 0,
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
  studioPreferences,
  onBackupRestored,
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

  const [activeTab, setActiveTab] = useState<LibrarySectionTab>('playlists');
  const [viewMode, setViewMode] = useState<PlaylistsViewMode>(readStoredViewMode);
  const [plusMenuOpen, setPlusMenuOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [opened, setOpened] = useState<OpenedCollection | null>(null);
  const [editorMode, setEditorMode] = useState<{
    readonly open: boolean;
    readonly editing: UserPlaylistCollection | null;
    readonly nonce: number;
  }>({ open: false, editing: null, nonce: 0 });

  const [confirmDeleteTrackId, setConfirmDeleteTrackId] = useState<string | null>(null);
  const [actionSheetTrackId, setActionSheetTrackId] = useState<string | null>(null);
  const [detailSearchQuery, setDetailSearchQuery] = useState('');
  const [detailSearchOpen, setDetailSearchOpen] = useState(false);
  const [detailMenuOpen, setDetailMenuOpen] = useState(false);
  const [organizing, setOrganizing] = useState(false);
  const [trackPickerOpen, setTrackPickerOpen] = useState(false);
  const [effectPanelOpen, setEffectPanelOpen] = useState(false);
  const [backupOpen, setBackupOpen] = useState(false);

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

  useEffect(() => {
    if (!plusMenuOpen && !detailMenuOpen && actionSheetTrackId === null) {
      return undefined;
    }
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setPlusMenuOpen(false);
        setDetailMenuOpen(false);
        setActionSheetTrackId(null);
        setConfirmDeleteTrackId(null);
      }
    };
    document.addEventListener('keydown', handleKeyDown);
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, [plusMenuOpen, detailMenuOpen, actionSheetTrackId]);

  const closeEditor = useCallback(
    () => setEditorMode((prev) => ({ ...prev, open: false, editing: null })),
    [],
  );
  const closeBackup = useCallback(() => setBackupOpen(false), []);
  const closeTrackPicker = useCallback(() => setTrackPickerOpen(false), []);

  function handleSelectTab(nextTab: LibrarySectionTab) {
    setActiveTab(nextTab);
    setPlusMenuOpen(false);
  }

  function handleToggleViewMode() {
    setViewMode((prev) => {
      const next: PlaylistsViewMode = prev === 'list' ? 'grid' : 'list';
      try {
        window.localStorage.setItem(VIEW_MODE_STORAGE_KEY, next);
      } catch {
        // Ignore storage restrictions
      }
      return next;
    });
  }

  function openCollection(next: OpenedCollection | null) {
    setOpened(next);
    setPlusMenuOpen(false);
    setDetailMenuOpen(false);
    setDetailSearchOpen(false);
    setActionSheetTrackId(null);
    setConfirmDeleteTrackId(null);
    setDetailSearchQuery('');
    setOrganizing(false);
    setTrackPickerOpen(false);
    setEffectPanelOpen(false);
  }

  function closeTrackActionSheet() {
    setActionSheetTrackId(null);
    setConfirmDeleteTrackId(null);
  }

  function openCreateEditor() {
    setEditorMode((prev) => ({ open: true, editing: null, nonce: prev.nonce + 1 }));
  }

  function openEditEditor(playlist: UserPlaylistCollection) {
    setEditorMode((prev) => ({ open: true, editing: playlist, nonce: prev.nonce + 1 }));
  }

  function handleSavePlaylistPayload(payload: SavePlaylistPayload): boolean {
    const savedId = androidBridge?.savePlaylist?.(JSON.stringify(payload));
    if (!savedId) {
      return false;
    }
    setEditorMode((prev) => ({ ...prev, open: false, editing: null }));
    refreshFromBridge();
    return true;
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
  const discoverAvailable =
    (listenAgainSupported &&
      (listenAgain.tracks.length > 0 || listenAgain.totalHistoryCount > 0)) ||
    (releasesSupported && (tracks.length > 0 || releases.items.length > 0)) ||
    (savedRadiosSupported && savedRadios.length > 0) ||
    (recapSupported &&
      (monthlyHistory.buckets.length > 0 ||
        monthlyHistory.startedAtMs > 0 ||
        tracks.length > 0));
  const downloadAvailable = typeof androidBridge?.startYoutubeAudioDownload === 'function';
  const effectiveTab: LibrarySectionTab =
    activeTab === 'discover' && !discoverAvailable
      ? 'playlists'
      : activeTab === 'download' && !downloadAvailable
        ? 'playlists'
        : activeTab;
  const downloadCompletedBadge =
    !status.busy && status.stage === 'DONE' && Boolean(status.trackId);

  function handleConfirmDeletePlaylist(editing: UserPlaylistCollection) {
    if (editing.isFavorites) return;
    if (androidBridge?.deletePlaylist?.(editing.id)) {
      setEditorMode((prev) => ({ ...prev, open: false, editing: null }));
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
    setActionSheetTrackId(null);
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
      {!hideHeader && (
        <header className="border-b border-studio-border bg-studio-card/90">
          <div className="mx-auto flex max-w-5xl items-center gap-3 px-4 py-3.5 sm:px-6">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-violet-500/20 text-violet-300 ring-1 ring-violet-500/40">
              <ListMusic className="h-4 w-4" aria-hidden="true" />
            </div>
            <h1 className="text-base font-semibold tracking-tight text-gray-100 sm:text-lg">
              Playlists
            </h1>
          </div>
        </header>
      )}

      <main
        className={`mx-auto max-w-5xl space-y-4 px-4 py-4 sm:px-6 ${
          nowPlaying ? 'pb-28' : ''
        }`}
      >
        {editorMode.open && (
          <BottomSheet
            label={editorMode.editing ? `Editar ${editorMode.editing.name}` : 'Nova playlist'}
            onClose={closeEditor}
          >
            <PlaylistFormModal
              key={editorMode.nonce}
              editing={editorMode.editing}
              tracksWithCover={tracksWithCover}
              customPresets={customPresets}
              onSave={handleSavePlaylistPayload}
              onDelete={handleConfirmDeletePlaylist}
              onClose={closeEditor}
            />
          </BottomSheet>
        )}

        {opened === null ? (
          <>
            <div className="relative flex items-center justify-between gap-2">
              <div
                role="group"
                aria-label="Seções da biblioteca"
                className="flex min-w-0 flex-wrap items-center gap-2"
              >
                <button
                  type="button"
                  aria-pressed={effectiveTab === 'playlists'}
                  onClick={() => handleSelectTab('playlists')}
                  className={`min-h-[44px] rounded-full px-4 text-sm font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                    effectiveTab === 'playlists'
                      ? 'bg-violet-600 text-white'
                      : 'border border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 hover:text-white'
                  }`}
                >
                  Playlists
                </button>
                {discoverAvailable && (
                  <button
                    type="button"
                    aria-pressed={effectiveTab === 'discover'}
                    onClick={() => handleSelectTab('discover')}
                    className={`min-h-[44px] rounded-full px-4 text-sm font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                      effectiveTab === 'discover'
                        ? 'bg-violet-600 text-white'
                        : 'border border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 hover:text-white'
                    }`}
                  >
                    Descobrir
                  </button>
                )}
                {downloadAvailable && (
                  <button
                    type="button"
                    aria-pressed={effectiveTab === 'download'}
                    onClick={() => handleSelectTab('download')}
                    className={`inline-flex min-h-[44px] items-center gap-1.5 rounded-full px-4 text-sm font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                      effectiveTab === 'download'
                        ? 'bg-violet-600 text-white'
                        : 'border border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 hover:text-white'
                    }`}
                  >
                    <span>Baixar</span>
                    {status.busy && (
                      <span className="rounded-full bg-black/30 px-1.5 py-0.5 text-xs font-semibold">
                        {status.progressPercent > 0 ? `${status.progressPercent}%` : '…'}
                      </span>
                    )}
                    {downloadCompletedBadge && (
                      <span
                        aria-hidden="true"
                        title="Download concluído"
                        className="h-2 w-2 rounded-full bg-emerald-400"
                      />
                    )}
                  </button>
                )}
              </div>

              <button
                type="button"
                aria-label="Mais ações de playlists"
                aria-expanded={plusMenuOpen}
                aria-haspopup="menu"
                onClick={() => setPlusMenuOpen((prev) => !prev)}
                className={`inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-full border transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                  plusMenuOpen
                    ? 'border-violet-400 bg-violet-600 text-white'
                    : 'border-studio-border bg-studio-card text-gray-100 hover:border-violet-500/60 hover:text-white'
                }`}
              >
                <Plus className="h-5 w-5" aria-hidden="true" />
              </button>

              {plusMenuOpen && (
                <div
                  role="menu"
                  aria-label="Ações de playlists"
                  className="absolute right-0 top-14 z-30 w-56 space-y-1 rounded-2xl border border-studio-border bg-studio-card p-1.5 shadow-2xl"
                >
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setPlusMenuOpen(false);
                      openCreateEditor();
                    }}
                    className="flex min-h-[44px] w-full items-center gap-2.5 rounded-xl px-3 text-left text-sm font-medium text-gray-100 transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                  >
                    <Plus className="h-4 w-4 text-violet-300" aria-hidden="true" />
                    <span>Nova playlist</span>
                  </button>
                  {androidBridge.pickDeviceAudioFiles && (
                    <button
                      type="button"
                      role="menuitem"
                      onClick={() => {
                        setPlusMenuOpen(false);
                        androidBridge.pickDeviceAudioFiles?.('');
                      }}
                      className="flex min-h-[44px] w-full items-center gap-2.5 rounded-xl px-3 text-left text-sm font-medium text-gray-100 transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                    >
                      <Smartphone className="h-4 w-4 text-violet-300" aria-hidden="true" />
                      <span>Adicionar do celular</span>
                    </button>
                  )}
                  {androidBridge.exportBackupToDownloads && (
                    <button
                      type="button"
                      role="menuitem"
                      onClick={() => {
                        setPlusMenuOpen(false);
                        setBackupOpen((prev) => !prev);
                      }}
                      className="flex min-h-[44px] w-full items-center gap-2.5 rounded-xl px-3 text-left text-sm font-medium text-gray-100 transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                    >
                      <Archive className="h-4 w-4 text-emerald-300" aria-hidden="true" />
                      <span>{backupOpen ? 'Fechar backup' : 'Backup'}</span>
                    </button>
                  )}
                </div>
              )}
            </div>

            {backupOpen && (
              <BottomSheet label="Backup e restauração" onClose={closeBackup}>
                <LazyPanelBoundary label="backup">
                  <LazyBackupPanel
                    bridge={androidBridge}
                    studioPreferences={studioPreferences}
                    onRestored={(result) => {
                      refreshFromBridge();
                      onBackupRestored?.(result);
                    }}
                    onClose={closeBackup}
                  />
                </LazyPanelBoundary>
              </BottomSheet>
            )}

            {effectiveTab === 'discover' && discoverAvailable ? (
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
            ) : effectiveTab === 'download' && downloadAvailable ? (
              <section className="rounded-2xl border border-studio-border bg-studio-card p-4 sm:p-5">
                <PlaylistDownloadBox
                  bridge={androidBridge}
                  status={status}
                  accountStatus={accountStatus}
                  onRefresh={refreshFromBridge}
                />
              </section>
            ) : (
              <>
                <div className="flex items-center gap-2">
                  <div className="relative flex-1">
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
                  <button
                    type="button"
                    aria-pressed={viewMode === 'grid'}
                    aria-label={viewMode === 'list' ? 'Ver como capas' : 'Ver como lista'}
                    onClick={handleToggleViewMode}
                    className="inline-flex min-h-[44px] shrink-0 items-center gap-1.5 rounded-xl border border-studio-border bg-studio-card px-3 text-xs font-semibold text-gray-200 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                  >
                    {viewMode === 'list' ? (
                      <>
                        <LayoutGrid className="h-4 w-4 text-violet-300" aria-hidden="true" />
                        <span>Capas</span>
                      </>
                    ) : (
                      <>
                        <List className="h-4 w-4 text-violet-300" aria-hidden="true" />
                        <span>Lista</span>
                      </>
                    )}
                  </button>
                </div>

                <section
                  aria-label="Coleções de playlists"
                  data-view-mode={viewMode}
                  className={
                    viewMode === 'grid'
                      ? 'grid grid-cols-2 gap-3 sm:grid-cols-3'
                      : 'grid grid-cols-1 gap-2.5 sm:grid-cols-2'
                  }
                >
                  {(() => {
                    const renderCollectionCard = ({
                      key,
                      title,
                      subtitle,
                      collectionTracks,
                      coverTrackId,
                      color,
                      isAll = false,
                      isFavorites = false,
                      effectBadge = null,
                      borderColor,
                      onOpen,
                      onEdit,
                      onPlay,
                    }: {
                      key: string;
                      title: string;
                      subtitle: string;
                      collectionTracks: readonly PersonalPlaylistTrack[];
                      coverTrackId?: string;
                      color: string;
                      isAll?: boolean;
                      isFavorites?: boolean;
                      effectBadge?: string | null;
                      borderColor?: string;
                      onOpen: () => void;
                      onEdit?: () => void;
                      onPlay: () => void;
                    }) => {
                      const isGrid = viewMode === 'grid';
                      return (
                        <article
                          key={key}
                          className={
                            isGrid
                              ? 'group flex flex-col justify-between gap-2.5 rounded-2xl border border-studio-border bg-studio-card p-3 transition hover:border-violet-500/50'
                              : 'flex items-center justify-between gap-2 rounded-2xl border border-studio-border bg-studio-card p-3 transition hover:border-violet-500/50'
                          }
                          style={borderColor ? { borderColor } : undefined}
                        >
                          <button
                            type="button"
                            onClick={onOpen}
                            className={
                              isGrid
                                ? 'flex w-full flex-col items-start gap-2.5 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400'
                                : 'flex min-h-[56px] min-w-0 flex-1 items-center gap-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400'
                            }
                          >
                            <PlaylistCover
                              tracks={collectionTracks}
                              coverTrackId={coverTrackId}
                              tracksById={tracksById}
                              color={color}
                              isAll={isAll}
                              isFavorites={isFavorites}
                              size={isGrid ? 'lg' : 'sm'}
                            />
                            <div className={isGrid ? 'w-full min-w-0' : 'min-w-0 flex-1'}>
                              <h2 className="truncate text-sm font-semibold text-gray-100">
                                {title}
                              </h2>
                              <p className="text-xs text-gray-400">{subtitle}</p>
                              {!isGrid && effectBadge && (
                                <span className="mt-1 inline-block rounded-full bg-violet-500/20 px-2 py-0.5 text-[10px] font-semibold text-violet-200">
                                  {effectBadge}
                                </span>
                              )}
                            </div>
                          </button>

                          <div
                            className={
                              isGrid
                                ? 'flex items-center justify-between gap-2 pt-0.5'
                                : 'flex shrink-0 items-center gap-1.5'
                            }
                          >
                            {isGrid && (
                              <div className="min-w-0 flex-1">
                                {effectBadge && (
                                  <span className="inline-block max-w-full truncate rounded-full bg-violet-500/20 px-2 py-0.5 text-[10px] font-semibold text-violet-200">
                                    {effectBadge}
                                  </span>
                                )}
                              </div>
                            )}
                            <div className="flex shrink-0 items-center gap-1.5">
                              {onEdit && (
                                <button
                                  type="button"
                                  onClick={onEdit}
                                  aria-label={`Editar ${title}`}
                                  className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-300 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                                >
                                  <Pencil className="h-4 w-4" aria-hidden="true" />
                                </button>
                              )}
                              <button
                                type="button"
                                disabled={busy || collectionTracks.length === 0}
                                onClick={onPlay}
                                aria-label={`Tocar ${title}`}
                                className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-full bg-violet-600 text-white shadow-sm shadow-violet-950/50 transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-35"
                              >
                                <Play className="h-4 w-4" aria-hidden="true" />
                              </button>
                            </div>
                          </div>
                        </article>
                      );
                    };

                    const favTracks = resolvePlaylistTracks(favoritesPlaylist);
                    return (
                      <>
                        {renderCollectionCard({
                          key: 'all-tracks',
                          title: 'Todas as músicas',
                          subtitle: `${tracks.length} ${tracks.length === 1 ? 'música' : 'músicas'}`,
                          collectionTracks: tracks,
                          color: DEFAULT_PLAYLIST_COLOR,
                          isAll: true,
                          onOpen: () => openCollection({ kind: 'all' }),
                          onPlay: () => onPlayTracks(tracks, 0),
                        })}
                        {renderCollectionCard({
                          key: favoritesPlaylist.id,
                          title: favoritesPlaylist.name,
                          subtitle: `${favTracks.length} ${favTracks.length === 1 ? 'música' : 'músicas'}`,
                          collectionTracks: favTracks,
                          coverTrackId: favoritesPlaylist.coverTrackId,
                          color: favoritesPlaylist.color,
                          isFavorites: true,
                          effectBadge: formatPlaylistEffectBadge(
                            favoritesPlaylist.effect,
                            customPresets,
                          ),
                          onOpen: () =>
                            openCollection({ kind: 'playlist', id: favoritesPlaylist.id }),
                          onEdit: () => openEditEditor(favoritesPlaylist),
                          onPlay: () =>
                            onPlayTracks(favTracks, 0, { effect: favoritesPlaylist.effect }),
                        })}
                        {filteredCustomPlaylists.map((playlist) => {
                          const plTracks = resolvePlaylistTracks(playlist);
                          return renderCollectionCard({
                            key: playlist.id,
                            title: playlist.name,
                            subtitle: `${plTracks.length} ${plTracks.length === 1 ? 'música' : 'músicas'}`,
                            collectionTracks: plTracks,
                            coverTrackId: playlist.coverTrackId,
                            color: playlist.color,
                            borderColor: `${playlist.color}55`,
                            effectBadge: formatPlaylistEffectBadge(playlist.effect, customPresets),
                            onOpen: () => openCollection({ kind: 'playlist', id: playlist.id }),
                            onEdit: () => openEditEditor(playlist),
                            onPlay: () =>
                              onPlayTracks(plTracks, 0, { effect: playlist.effect }),
                          });
                        })}
                      </>
                    );
                  })()}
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
            )}
          </>
        ) : (
          (() => {
            const detailTitle =
              opened.kind === 'all'
                ? 'Todas as músicas'
                : activeOpenedPlaylist?.name ?? 'Playlist';
            const detailColor =
              opened.kind === 'all'
                ? DEFAULT_PLAYLIST_COLOR
                : activeOpenedPlaylist?.color ?? DEFAULT_PLAYLIST_COLOR;
            const totalDurationLabel = formatPlaylistTotalDuration(fullDetailTracks);
            const countLabel = `${fullDetailTracks.length} ${
              fullDetailTracks.length === 1 ? 'música' : 'músicas'
            }`;
            const effectBadgeLabel = activeOpenedPlaylist
              ? formatPlaylistEffectBadge(activeOpenedPlaylist.effect, customPresets) ??
                'Usar efeito do Estúdio'
              : null;
            const hasDetailMenuActions = Boolean(
              activeOpenedPlaylist || androidBridge.pickDeviceAudioFiles,
            );
            const actionSheetTrack = actionSheetTrackId
              ? activeDetailTracks.find((t) => t.id === actionSheetTrackId) ??
                tracksById.get(actionSheetTrackId) ??
                null
              : null;
            const actionSheetIsFav = actionSheetTrack
              ? favoritesIdSet.has(actionSheetTrack.id)
              : false;

            return (
              <section className="space-y-4 rounded-2xl border border-studio-border bg-studio-card pb-4 sm:pb-5">
                <div
                  className="rounded-t-2xl"
                  style={{
                    background: `linear-gradient(180deg, ${detailColor}40 0%, rgba(22, 26, 36, 0) 100%)`,
                  }}
                >
                  <div className="relative flex items-center justify-between px-4 pt-3.5 sm:px-5">
                    <button
                      type="button"
                      onClick={() => openCollection(null)}
                      aria-label="Voltar para todas as playlists"
                      className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-full border border-studio-border/80 bg-studio-bg/80 text-gray-200 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                    >
                      <ArrowLeft className="h-4 w-4" aria-hidden="true" />
                    </button>

                    <div className="flex items-center gap-2">
                      {organizing && activeOpenedPlaylist && (
                        <button
                          type="button"
                          onClick={() => setOrganizing(false)}
                          className="min-h-[44px] rounded-full bg-violet-600 px-4 text-xs font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                        >
                          Concluir
                        </button>
                      )}
                      {hasDetailMenuActions && (
                        <button
                          type="button"
                          aria-label="Mais ações da playlist"
                          aria-expanded={detailMenuOpen}
                          aria-haspopup="menu"
                          onClick={() => setDetailMenuOpen((prev) => !prev)}
                          className={`inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-full border transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                            detailMenuOpen
                              ? 'border-violet-400 bg-violet-600 text-white'
                              : 'border-studio-border/80 bg-studio-bg/80 text-gray-100 hover:border-violet-500/60 hover:text-white'
                          }`}
                        >
                          <MoreHorizontal className="h-5 w-5" aria-hidden="true" />
                        </button>
                      )}
                    </div>

                    {detailMenuOpen && hasDetailMenuActions && (
                      <div
                        role="menu"
                        aria-label="Ações da playlist"
                        className="absolute right-4 top-16 z-30 w-56 space-y-1 rounded-2xl border border-studio-border bg-studio-card p-1.5 shadow-2xl sm:right-5"
                      >
                        {activeOpenedPlaylist && (
                          <button
                            type="button"
                            role="menuitem"
                            onClick={() => {
                              setDetailMenuOpen(false);
                              setTrackPickerOpen((prev) => !prev);
                            }}
                            className="flex min-h-[44px] w-full items-center gap-2.5 rounded-xl px-3 text-left text-sm font-medium text-gray-100 transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                          >
                            <Plus className="h-4 w-4 text-violet-300" aria-hidden="true" />
                            <span>Adicionar músicas</span>
                          </button>
                        )}
                        {androidBridge.pickDeviceAudioFiles && (
                          <button
                            type="button"
                            role="menuitem"
                            onClick={() => {
                              setDetailMenuOpen(false);
                              androidBridge.pickDeviceAudioFiles?.(
                                activeOpenedPlaylist?.id ?? '',
                              );
                            }}
                            className="flex min-h-[44px] w-full items-center gap-2.5 rounded-xl px-3 text-left text-sm font-medium text-gray-100 transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                          >
                            <Smartphone
                              className="h-4 w-4 text-violet-300"
                              aria-hidden="true"
                            />
                            <span>Adicionar do celular</span>
                          </button>
                        )}
                        {activeOpenedPlaylist && fullDetailTracks.length > 1 && (
                          <button
                            type="button"
                            role="menuitem"
                            disabled={normalizedDetailQuery.length > 0}
                            onClick={() => {
                              setDetailMenuOpen(false);
                              setOrganizing((prev) => !prev);
                            }}
                            className="flex min-h-[44px] w-full items-center gap-2.5 rounded-xl px-3 text-left text-sm font-medium text-gray-100 transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-40"
                          >
                            <ListMusic className="h-4 w-4 text-cyan-300" aria-hidden="true" />
                            <span>{organizing ? 'Concluir organização' : 'Organizar'}</span>
                          </button>
                        )}
                        {activeOpenedPlaylist && (
                          <button
                            type="button"
                            role="menuitem"
                            onClick={() => {
                              setDetailMenuOpen(false);
                              openEditEditor(activeOpenedPlaylist);
                            }}
                            className="flex min-h-[44px] w-full items-center gap-2.5 rounded-xl px-3 text-left text-sm font-medium text-gray-100 transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                          >
                            <Pencil className="h-4 w-4 text-gray-300" aria-hidden="true" />
                            <span>Editar</span>
                          </button>
                        )}
                      </div>
                    )}
                  </div>

                  <div className="flex flex-col items-center px-4 pb-3 pt-2 text-center sm:px-5">
                    <div className="w-36 rounded-2xl shadow-2xl shadow-black/50 sm:w-40">
                      <PlaylistCover
                        tracks={fullDetailTracks}
                        coverTrackId={activeOpenedPlaylist?.coverTrackId}
                        tracksById={tracksById}
                        color={detailColor}
                        isAll={opened.kind === 'all'}
                        isFavorites={Boolean(activeOpenedPlaylist?.isFavorites)}
                        size="lg"
                      />
                    </div>
                    <h2 className="mt-3.5 max-w-full truncate text-lg font-bold tracking-tight text-white">
                      {detailTitle}
                    </h2>
                    <p className="mt-0.5 text-xs text-gray-400">
                      {totalDurationLabel
                        ? `${countLabel} · ${totalDurationLabel}`
                        : countLabel}
                    </p>
                    {activeOpenedPlaylist && effectBadgeLabel && (
                      <button
                        type="button"
                        aria-expanded={effectPanelOpen}
                        aria-label={effectPanelOpen ? 'Fechar efeito' : 'Alterar efeito'}
                        onClick={() => setEffectPanelOpen((prev) => !prev)}
                        className={`mt-2.5 inline-flex min-h-[36px] max-w-full items-center gap-1.5 rounded-full border px-3.5 py-1 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                          effectPanelOpen
                            ? 'border-violet-400 bg-violet-600/25 text-white'
                            : 'border-violet-500/35 bg-violet-500/15 text-violet-200 hover:border-violet-400/60 hover:text-white'
                        }`}
                      >
                        <Sparkles
                          className="h-3.5 w-3.5 shrink-0 text-violet-300"
                          aria-hidden="true"
                        />
                        <span className="truncate">{effectBadgeLabel}</span>
                      </button>
                    )}
                  </div>
                </div>

                <div className="flex items-center justify-between gap-2 px-4 sm:px-5">
                  <button
                    type="button"
                    aria-expanded={detailSearchOpen}
                    aria-label={
                      detailSearchOpen
                        ? 'Fechar busca na playlist'
                        : 'Abrir busca na playlist'
                    }
                    onClick={() => {
                      if (detailSearchOpen) {
                        setDetailSearchOpen(false);
                        setDetailSearchQuery('');
                      } else {
                        setDetailSearchOpen(true);
                      }
                    }}
                    className={`inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-full border transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                      detailSearchOpen
                        ? 'border-violet-400 bg-violet-600/20 text-violet-100'
                        : 'border-studio-border bg-studio-bg text-gray-200 hover:border-violet-500/60 hover:text-white'
                    }`}
                  >
                    {detailSearchOpen ? (
                      <X className="h-4 w-4" aria-hidden="true" />
                    ) : (
                      <Search className="h-4 w-4" aria-hidden="true" />
                    )}
                  </button>

                  <div className="flex items-center gap-2.5">
                    <button
                      type="button"
                      disabled={busy || activeDetailTracks.length === 0}
                      onClick={() =>
                        onPlayTracks(activeDetailTracks, 0, {
                          shuffle: true,
                          effect: activeOpenedPlaylist?.effect ?? null,
                        })
                      }
                      aria-label="Aleatório"
                      className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-full border border-studio-border bg-studio-bg text-gray-200 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-45"
                    >
                      <Shuffle className="h-4 w-4" aria-hidden="true" />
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
                      aria-label="Tocar"
                      className="inline-flex h-14 w-14 shrink-0 items-center justify-center rounded-full bg-violet-600 text-white shadow-lg shadow-violet-950/60 transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-45"
                    >
                      <Play className="h-5 w-5 fill-current pl-0.5" aria-hidden="true" />
                    </button>
                  </div>
                </div>

                {effectPanelOpen && activeOpenedPlaylist && (
                  <div className="px-4 sm:px-5">
                    <PlaylistEffectPicker
                      value={activeOpenedPlaylist.effect}
                      customPresets={customPresets}
                      onChange={(nextEffect) =>
                        handleUpdatePlaylistEffect(activeOpenedPlaylist, nextEffect)
                      }
                    />
                  </div>
                )}

                {trackPickerOpen && activeOpenedPlaylist && (
                  <BottomSheet label="Escolher músicas" onClose={closeTrackPicker}>
                    <LazyPanelBoundary label="seletor de músicas">
                      <LazyPlaylistTrackPickerModal
                        playlistName={activeOpenedPlaylist.name}
                        allTracks={tracks}
                        existingTrackIds={activeOpenedPlaylist.trackIds}
                        onConfirm={(selectedIds) =>
                          handleAddTracksToPlaylist(activeOpenedPlaylist, selectedIds)
                        }
                        onClose={closeTrackPicker}
                      />
                    </LazyPanelBoundary>
                  </BottomSheet>
                )}

                {(detailSearchOpen || detailSearchQuery.length > 0) && (
                  <div className="px-4 sm:px-5">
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
                        placeholder="Buscar música ou artista nesta playlist..."
                        className="min-h-[44px] w-full rounded-xl border border-studio-border bg-studio-bg pl-10 pr-3 text-sm text-gray-100 placeholder:text-gray-500 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
                      />
                    </div>
                  </div>
                )}

                <div className="px-4 sm:px-5">
                  {activeDetailTracks.length === 0 ? (
                    fullDetailTracks.length > 0 ? (
                      <EmptyState
                        icon={Search}
                        message={`Nenhuma música encontrada para "${detailSearchQuery.trim()}".`}
                      />
                    ) : opened.kind === 'all' ? (
                      <EmptyState
                        variant="screen"
                        icon={Music}
                        title="Nenhuma música no celular ainda"
                        message="Baixe pelo link do YouTube ou adicione arquivos do celular."
                        actions={[
                          ...(downloadAvailable
                            ? [
                                {
                                  label: 'Baixar por link',
                                  icon: ArrowDownToLine,
                                  primary: true,
                                  onClick: () => {
                                    openCollection(null);
                                    handleSelectTab('download');
                                  },
                                },
                              ]
                            : []),
                          ...(androidBridge?.pickDeviceAudioFiles
                            ? [
                                {
                                  label: 'Adicionar do celular',
                                  icon: Smartphone,
                                  onClick: () => androidBridge.pickDeviceAudioFiles?.(''),
                                },
                              ]
                            : []),
                        ]}
                      />
                    ) : (
                      <EmptyState
                        variant="screen"
                        icon={ListMusic}
                        title="Esta playlist está vazia"
                        message="Escolha músicas que já estão no celular."
                        actions={[
                          ...(activeOpenedPlaylist
                            ? [
                                {
                                  label: 'Adicionar músicas',
                                  icon: Plus,
                                  primary: true,
                                  onClick: () => setTrackPickerOpen(true),
                                },
                              ]
                            : []),
                          ...(androidBridge?.pickDeviceAudioFiles
                            ? [
                                {
                                  label: 'Do celular',
                                  icon: Smartphone,
                                  onClick: () =>
                                    androidBridge.pickDeviceAudioFiles?.(
                                      activeOpenedPlaylist?.id ?? '',
                                    ),
                                },
                              ]
                            : []),
                        ]}
                      />
                    )
                  ) : (
                    <ol className="divide-y divide-studio-border/40" aria-label="Faixas da playlist">
                {activeDetailTracks.map((track, index) => {
                  const isFav = favoritesIdSet.has(track.id);
                  const isCurrentTrack = nowPlaying?.title === track.title;
                  const artistLabel = formatTrackArtistLabel(track);
                  const durationLabel =
                    track.durationSeconds > 0 ? formatTrackDuration(track.durationSeconds) : '';
                  const subtitle = durationLabel ? `${artistLabel} · ${durationLabel}` : artistLabel;
                  const showOrganizeArrows =
                    organizing && activeOpenedPlaylist && normalizedDetailQuery.length === 0;

                  return (
                    <li
                      key={track.id}
                      className="flex items-center justify-between gap-2 py-1.5"
                    >
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() =>
                          onPlayTracks(activeDetailTracks, index, {
                            shuffle: false,
                            effect: activeOpenedPlaylist?.effect ?? null,
                          })
                        }
                        className="flex min-h-[52px] min-w-0 flex-1 items-center gap-3 rounded-xl px-1.5 py-1 text-left transition hover:bg-white/[0.03] focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-50"
                      >
                        <TrackThumbnail track={track} sizeClassName="h-11 w-11" />
                        <div className="min-w-0 flex-1">
                          <p
                            className={`truncate text-sm font-semibold ${
                              isCurrentTrack ? 'text-violet-300' : 'text-gray-100'
                            }`}
                          >
                            {track.title}
                          </p>
                          <p className="truncate text-xs text-gray-400">{subtitle}</p>
                        </div>
                      </button>

                      {showOrganizeArrows ? (
                        <div className="flex shrink-0 items-center gap-1.5">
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
                            className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-200 hover:border-violet-500/60 disabled:opacity-35"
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
                            className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-200 hover:border-violet-500/60 disabled:opacity-35"
                          >
                            <ChevronDown className="h-4 w-4" aria-hidden="true" />
                          </button>
                        </div>
                      ) : (
                        <div className="flex shrink-0 items-center gap-1">
                          {isFav && (
                            <Heart
                              className="h-3.5 w-3.5 shrink-0 fill-pink-400 text-pink-400"
                              aria-hidden="true"
                            />
                          )}
                          <button
                            type="button"
                            aria-label={`Mais ações de ${track.title}`}
                            aria-haspopup="dialog"
                            onClick={() => {
                              setConfirmDeleteTrackId(null);
                              setActionSheetTrackId(track.id);
                            }}
                            className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-full text-gray-300 transition hover:bg-white/5 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                          >
                            <MoreHorizontal className="h-5 w-5" aria-hidden="true" />
                          </button>
                        </div>
                      )}
                    </li>
                  );
                })}
                </ol>
                  )}
                </div>

                {actionSheetTrack && (
                  <div
                    onClick={closeTrackActionSheet}
                    className="fixed inset-0 z-50 flex items-end justify-center bg-black/60 backdrop-blur-[2px]"
                  >
                    <div
                      role="dialog"
                      aria-modal="true"
                      aria-label={`Ações para ${actionSheetTrack.title}`}
                      onClick={(e) => e.stopPropagation()}
                      className="w-full max-w-lg rounded-t-3xl border-t border-studio-border bg-studio-card px-4 pb-6 pt-3 shadow-2xl"
                    >
                      <div className="mx-auto mb-3 h-1 w-10 rounded-full bg-gray-600" />
                      <div className="flex items-center justify-between gap-3 border-b border-studio-border/60 pb-3">
                        <div className="flex min-w-0 items-center gap-3">
                          <TrackThumbnail track={actionSheetTrack} sizeClassName="h-11 w-11" />
                          <div className="min-w-0">
                            <p className="truncate text-sm font-semibold text-gray-100">
                              {actionSheetTrack.title}
                            </p>
                            <p className="truncate text-xs text-gray-400">
                              {formatTrackArtistLabel(actionSheetTrack)}
                            </p>
                          </div>
                        </div>
                        <button
                          type="button"
                          onClick={closeTrackActionSheet}
                          aria-label="Fechar ações da música"
                          className="inline-flex h-10 w-10 shrink-0 items-center justify-center rounded-full text-gray-400 transition hover:bg-white/5 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                        >
                          <X className="h-4 w-4" aria-hidden="true" />
                        </button>
                      </div>

                      <div className="mt-2 space-y-1">
                        <button
                          type="button"
                          onClick={() => {
                            handleToggleFavorite(actionSheetTrack.id);
                            closeTrackActionSheet();
                          }}
                          aria-label={
                            actionSheetIsFav
                              ? `Remover ${actionSheetTrack.title} de Favoritas`
                              : `Adicionar ${actionSheetTrack.title} a Favoritas`
                          }
                          className="flex min-h-[48px] w-full items-center gap-3 rounded-xl px-3 text-left text-sm font-medium text-gray-100 transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-pink-400"
                        >
                          <Heart
                            className={`h-4 w-4 shrink-0 ${
                              actionSheetIsFav ? 'fill-pink-400 text-pink-400' : 'text-pink-300'
                            }`}
                            aria-hidden="true"
                          />
                          <span>
                            {actionSheetIsFav ? 'Tirar de Favoritas' : 'Favoritar'}
                          </span>
                        </button>

                        {onOpenRadio && (
                          <button
                            type="button"
                            onClick={() => {
                              onOpenRadio(actionSheetTrack);
                              closeTrackActionSheet();
                            }}
                            aria-label={`Abrir rádio de ${actionSheetTrack.title}`}
                            className="flex min-h-[48px] w-full items-center gap-3 rounded-xl px-3 text-left text-sm font-medium text-gray-100 transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400"
                          >
                            <Radio className="h-4 w-4 shrink-0 text-cyan-300" aria-hidden="true" />
                            <span>Rádio desta música</span>
                          </button>
                        )}

                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => {
                            onAddTrackToQueue(actionSheetTrack);
                            closeTrackActionSheet();
                          }}
                          aria-label={`Adicionar ${actionSheetTrack.title} à fila`}
                          className="flex min-h-[48px] w-full items-center gap-3 rounded-xl px-3 text-left text-sm font-medium text-gray-100 transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-45"
                        >
                          <Plus className="h-4 w-4 shrink-0 text-violet-300" aria-hidden="true" />
                          <span>Adicionar à fila</span>
                        </button>

                        {opened.kind === 'all' &&
                          androidBridge.exportPersonalPlaylistTrackToDownloads && (
                            <button
                              type="button"
                              onClick={() => {
                                androidBridge.exportPersonalPlaylistTrackToDownloads?.(
                                  actionSheetTrack.id,
                                );
                                closeTrackActionSheet();
                              }}
                              aria-label={`Salvar ${actionSheetTrack.title} em Downloads`}
                              className="flex min-h-[48px] w-full items-center gap-3 rounded-xl px-3 text-left text-sm font-medium text-gray-100 transition hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                            >
                              <ArrowDownToLine
                                className="h-4 w-4 shrink-0 text-emerald-300"
                                aria-hidden="true"
                              />
                              <span>Salvar em Downloads</span>
                            </button>
                          )}

                        <div className="mt-1 border-t border-studio-border/60 pt-1.5">
                          {opened.kind === 'all' ? (
                            confirmDeleteTrackId === actionSheetTrack.id ? (
                              <div className="space-y-2.5 rounded-xl border border-rose-500/40 bg-rose-500/10 p-3 text-xs text-rose-100">
                                <p>
                                  Apagar do aparelho remove o arquivo e tira de todas as playlists.
                                </p>
                                <div className="flex items-center justify-end gap-2">
                                  <button
                                    type="button"
                                    onClick={() => setConfirmDeleteTrackId(null)}
                                    className="min-h-[40px] rounded-xl border border-studio-border px-3 text-gray-200 hover:text-white"
                                  >
                                    Cancelar
                                  </button>
                                  <button
                                    type="button"
                                    onClick={() =>
                                      handleConfirmDeleteDeviceTrack(actionSheetTrack.id)
                                    }
                                    className="min-h-[40px] rounded-xl bg-rose-600 px-3.5 font-semibold text-white hover:bg-rose-500"
                                  >
                                    Confirmar exclusão
                                  </button>
                                </div>
                              </div>
                            ) : (
                              <button
                                type="button"
                                onClick={() => setConfirmDeleteTrackId(actionSheetTrack.id)}
                                aria-label={`Excluir ${actionSheetTrack.title} do aparelho`}
                                className="flex min-h-[48px] w-full items-center gap-3 rounded-xl px-3 text-left text-sm font-medium text-rose-300 transition hover:bg-rose-500/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-400"
                              >
                                <Trash2 className="h-4 w-4 shrink-0" aria-hidden="true" />
                                <span>Excluir do aparelho</span>
                              </button>
                            )
                          ) : (
                            activeOpenedPlaylist && (
                              <button
                                type="button"
                                onClick={() => {
                                  handleRemoveFromPlaylist(
                                    activeOpenedPlaylist,
                                    actionSheetTrack.id,
                                  );
                                  closeTrackActionSheet();
                                }}
                                aria-label={`Tirar ${actionSheetTrack.title} da playlist`}
                                className="flex min-h-[48px] w-full items-center gap-3 rounded-xl px-3 text-left text-sm font-medium text-rose-300 transition hover:bg-rose-500/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-400"
                              >
                                <Trash2 className="h-4 w-4 shrink-0" aria-hidden="true" />
                                <span>Tirar da playlist</span>
                              </button>
                            )
                          )}
                        </div>
                      </div>
                    </div>
                  </div>
                )}
              </section>
            );
          })()
        )}

        <PlaylistMiniPlayer
          track={nowPlaying}
          isPlaying={isPlaying}
          hasNext={hasNext}
          effectLabel={activeEffectLabel}
          isShuffled={isShuffled}
          canShuffle={canShuffle}
          progressStore={progressStore}
          durationSeconds={durationSeconds}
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
