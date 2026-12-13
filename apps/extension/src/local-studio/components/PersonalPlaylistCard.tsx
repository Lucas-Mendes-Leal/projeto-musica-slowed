import {
  ArrowDownToLine,
  ChevronDown,
  ChevronUp,
  Play,
  Plus,
  Trash2,
} from 'lucide-react';
import { useCallback, useEffect, useState } from 'react';
import {
  DEFAULT_YOUTUBE_ACCOUNT_STATUS,
  IDLE_YOUTUBE_DOWNLOAD_STATUS,
  getAndroidBridge,
  parsePersonalPlaylistJson,
  parseYouTubeAccountStatusJson,
  parseYoutubeDownloadStatusJson,
  type AndroidBridgeGlobalScope,
  type PersonalPlaylistTrack,
  type SlowCoreAndroidBridge,
  type YouTubeAccountStatus,
  type YoutubeDownloadStatus,
} from '../../android/androidBridge';
import {
  PlaylistDownloadBox,
  TrackThumbnail,
  formatTrackDuration,
  formatTrackFormatLabel,
  formatTrackSizeMb,
} from './PlaylistDownloadBox';

export interface PersonalPlaylistCardProps {
  readonly busy?: boolean;
  /** Para testes; por padrao usa a ponte do APK Android. */
  readonly bridge?: SlowCoreAndroidBridge | null;
  onPlayTracks(tracks: readonly PersonalPlaylistTrack[], startIndex: number): void;
  onAddTrackToQueue(track: PersonalPlaylistTrack): void;
}

const iconActionClass =
  'inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-300 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:opacity-35';

/**
 * Baixa o audio de videos do YouTube no aparelho e gerencia a Minha Playlist
 * offline (usado como fallback em APKs sem a aba Playlists).
 */
export function PersonalPlaylistCard({
  busy = false,
  bridge,
  onPlayTracks,
  onAddTrackToQueue,
}: PersonalPlaylistCardProps) {
  const androidBridge = bridge === undefined ? getAndroidBridge() : bridge;
  const [tracks, setTracks] = useState<PersonalPlaylistTrack[]>(() =>
    androidBridge?.getPersonalPlaylistJson
      ? parsePersonalPlaylistJson(androidBridge.getPersonalPlaylistJson())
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
  const [organizing, setOrganizing] = useState(false);

  const refreshFromBridge = useCallback(() => {
    if (!androidBridge) return;
    if (androidBridge.getPersonalPlaylistJson) {
      setTracks(parsePersonalPlaylistJson(androidBridge.getPersonalPlaylistJson()));
    }
    if (androidBridge.getYoutubeDownloadStatusJson) {
      setStatus(parseYoutubeDownloadStatusJson(androidBridge.getYoutubeDownloadStatusJson()));
    }
    if (androidBridge.getYouTubeAccountStatusJson) {
      setAccountStatus(parseYouTubeAccountStatusJson(androidBridge.getYouTubeAccountStatusJson()));
    }
  }, [androidBridge]);

  useEffect(() => {
    if (!androidBridge?.getPersonalPlaylistJson) {
      return undefined;
    }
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

  if (!androidBridge?.getPersonalPlaylistJson || !androidBridge?.startYoutubeAudioDownload) {
    return null;
  }

  function handleRemove(trackId: string) {
    androidBridge?.removePersonalPlaylistTrack?.(trackId);
    refreshFromBridge();
  }

  function handleMove(trackId: string, direction: -1 | 1) {
    androidBridge?.movePersonalPlaylistTrack?.(trackId, direction);
    refreshFromBridge();
  }

  function handleExport(trackId: string) {
    androidBridge?.exportPersonalPlaylistTrackToDownloads?.(trackId);
  }

  return (
    <section
      aria-labelledby="personal-playlist-title"
      className="space-y-4 rounded-2xl border border-studio-border bg-studio-card p-4 sm:p-5"
    >
      <PlaylistDownloadBox
        bridge={androidBridge}
        status={status}
        accountStatus={accountStatus}
        headingId="personal-playlist-title"
        title="Minha Playlist · YouTube Offline"
        onRefresh={refreshFromBridge}
      />

      <div className="space-y-2.5 rounded-xl border border-studio-border bg-studio-bg/60 p-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-gray-400">
            Salvas no aparelho ({tracks.length}{' '}
            {tracks.length === 1 ? 'faixa' : 'faixas'})
          </h3>

          {tracks.length > 0 && (
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                disabled={busy}
                onClick={() => onPlayTracks(tracks, 0)}
                className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl bg-violet-600 px-3 text-xs font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-45"
              >
                <Play className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Tocar playlist</span>
              </button>

              <button
                type="button"
                onClick={() => setOrganizing((prev) => !prev)}
                aria-pressed={organizing}
                className={`inline-flex min-h-[44px] items-center rounded-xl border px-3 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 ${
                  organizing
                    ? 'border-violet-500/60 bg-violet-500/15 text-violet-100'
                    : 'border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 hover:text-white'
                }`}
              >
                {organizing ? 'Concluir' : 'Organizar'}
              </button>
            </div>
          )}
        </div>

        {tracks.length === 0 ? (
          <p className="py-2 text-xs text-gray-500">
            Sua playlist ainda está vazia. Cole um link do YouTube acima ou use
            Compartilhar → SlowCore Studio no app do YouTube.
          </p>
        ) : (
          <ol className="space-y-1.5" aria-label="Músicas salvas na Minha Playlist">
            {tracks.map((track, index) => {
              const sizeText = formatTrackSizeMb(track.sizeBytes);
              const channelLabel = track.author ? `Canal: ${track.author}` : 'YouTube';
              const formatLabel = formatTrackFormatLabel(track.fileName);
              const isHighBitrate = track.audioBitrateKbps >= 200;
              const bitrateLabel =
                track.audioBitrateKbps > 0
                  ? `${track.audioBitrateKbps} kbps${isHighBitrate ? ' ★' : ''}`
                  : null;
              const metaParts = [
                formatLabel,
                bitrateLabel,
                formatTrackDuration(track.durationSeconds),
                sizeText || null,
              ].filter(Boolean);

              return (
                <li
                  key={track.id}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-studio-border/60 bg-studio-card/60 px-2 py-1.5"
                >
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => onPlayTracks(tracks, index)}
                    className="flex min-h-[52px] min-w-[55%] flex-1 basis-0 items-center gap-2.5 rounded-lg px-1.5 py-1 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:opacity-50"
                  >
                    <TrackThumbnail track={track} />
                    <div className="flex min-w-0 flex-1 flex-col justify-center">
                      <span className="truncate text-xs font-semibold text-gray-100">
                        {index + 1}. {track.title}
                      </span>
                      <span className="truncate text-[11px] font-medium text-violet-200/90">
                        {channelLabel}
                      </span>
                      <span className="truncate text-[11px] text-gray-400">
                        {metaParts.join(' · ')}
                      </span>
                    </div>
                  </button>

                  {organizing ? (
                    <div className="flex shrink-0 items-center gap-1.5">
                      <button
                        type="button"
                        disabled={index === 0}
                        onClick={() => handleMove(track.id, -1)}
                        aria-label={`Subir ${track.title}`}
                        className={iconActionClass}
                      >
                        <ChevronUp className="h-4 w-4" aria-hidden="true" />
                      </button>
                      <button
                        type="button"
                        disabled={index === tracks.length - 1}
                        onClick={() => handleMove(track.id, 1)}
                        aria-label={`Descer ${track.title}`}
                        className={iconActionClass}
                      >
                        <ChevronDown className="h-4 w-4" aria-hidden="true" />
                      </button>
                      {androidBridge.exportPersonalPlaylistTrackToDownloads && (
                        <button
                          type="button"
                          onClick={() => handleExport(track.id)}
                          aria-label={`Salvar ${track.title} em Downloads`}
                          title="Salvar em Downloads"
                          className={iconActionClass}
                        >
                          <ArrowDownToLine className="h-4 w-4" aria-hidden="true" />
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => handleRemove(track.id)}
                        aria-label={`Excluir ${track.title}`}
                        className={`${iconActionClass} hover:border-rose-500/60 hover:text-rose-200`}
                      >
                        <Trash2 className="h-4 w-4" aria-hidden="true" />
                      </button>
                    </div>
                  ) : (
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => onAddTrackToQueue(track)}
                      aria-label={`Adicionar ${track.title} à fila`}
                      className="inline-flex min-h-[44px] shrink-0 items-center gap-1 rounded-xl border border-studio-border bg-studio-bg px-3 text-xs font-medium text-gray-200 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:opacity-45"
                    >
                      <Plus className="h-3.5 w-3.5" aria-hidden="true" />
                      <span>Fila</span>
                    </button>
                  )}
                </li>
              );
            })}
          </ol>
        )}
      </div>
    </section>
  );
}
