import {
  ArrowDownToLine,
  ChevronDown,
  ChevronUp,
  Download,
  ListMusic,
  Music,
  Play,
  Plus,
  RefreshCw,
  Trash2,
  X,
} from 'lucide-react';
import { useCallback, useEffect, useState, type FormEvent } from 'react';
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

export interface PersonalPlaylistCardProps {
  readonly busy?: boolean;
  /** Para testes; por padrao usa a ponte do APK Android. */
  readonly bridge?: SlowCoreAndroidBridge | null;
  onPlayTracks(tracks: readonly PersonalPlaylistTrack[], startIndex: number): void;
  onAddTrackToQueue(track: PersonalPlaylistTrack): void;
}

function formatDuration(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds <= 0) return '--:--';
  const total = Math.round(seconds);
  const mins = Math.floor(total / 60);
  const secs = total % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

function formatSizeMb(sizeBytes: number): string {
  if (!Number.isFinite(sizeBytes) || sizeBytes <= 0) return '';
  const mb = sizeBytes / (1024 * 1024);
  return `${mb < 1 ? mb.toFixed(1) : mb.toFixed(1)} MB`;
}

function formatAudioFormatLabel(fileName: string): string {
  const match = /\.([A-Za-z0-9]{2,5})$/.exec(fileName);
  return match ? match[1]!.toUpperCase() : 'M4A';
}

function resolveCoverUrl(track: PersonalPlaylistTrack): string {
  if (track.thumbnailUrl) return track.thumbnailUrl;
  if (track.videoId) return `https://i.ytimg.com/vi/${track.videoId}/hqdefault.jpg`;
  return '';
}

function TrackThumbnail({ track }: { readonly track: PersonalPlaylistTrack }) {
  const [failed, setFailed] = useState(false);
  const coverUrl = resolveCoverUrl(track);

  useEffect(() => {
    setFailed(false);
  }, [coverUrl]);

  if (!coverUrl || failed) {
    return (
      <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-lg border border-studio-border bg-studio-bg text-violet-300">
        <Music className="h-5 w-5" aria-hidden="true" />
      </div>
    );
  }

  return (
    <img
      src={coverUrl}
      alt={`Capa de ${track.title}`}
      loading="lazy"
      onError={() => setFailed(true)}
      className="h-12 w-12 shrink-0 rounded-lg border border-studio-border object-cover bg-studio-bg"
    />
  );
}

const iconActionClass =
  'inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-300 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:opacity-35';

/**
 * Baixa o audio de videos do YouTube no aparelho e gerencia a Minha Playlist
 * offline (somente dentro do APK Android).
 */
export function PersonalPlaylistCard({
  busy = false,
  bridge,
  onPlayTracks,
  onAddTrackToQueue,
}: PersonalPlaylistCardProps) {
  const androidBridge = bridge === undefined ? getAndroidBridge() : bridge;
  const [urlInput, setUrlInput] = useState('');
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
  const [localError, setLocalError] = useState<string | null>(null);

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

  function handleDownloadSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!androidBridge?.startYoutubeAudioDownload) return;
    const trimmed = urlInput.trim();
    if (!trimmed) {
      setLocalError('Cole um link de vídeo do YouTube ou YouTube Music.');
      return;
    }
    setLocalError(null);
    const started = androidBridge.startYoutubeAudioDownload(trimmed, '');
    refreshFromBridge();
    if (started) {
      setUrlInput('');
    }
  }

  function handleCancel() {
    androidBridge?.cancelYoutubeAudioDownload?.();
    refreshFromBridge();
  }

  function handleUpdateEngine() {
    setLocalError(null);
    androidBridge?.updateYoutubeDownloaderEngine?.();
    refreshFromBridge();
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

  const showStatusBanner =
    localError !== null || (status.stage !== 'IDLE' && status.message.length > 0);
  const isErrorBanner = localError !== null || status.stage === 'ERROR';

  return (
    <section
      aria-labelledby="personal-playlist-title"
      className="space-y-4 rounded-2xl border border-studio-border bg-studio-card p-4 sm:p-5"
    >
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex items-start gap-3">
          <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-violet-500/15 text-violet-300">
            <ListMusic className="h-5 w-5" aria-hidden="true" />
          </div>
          <div>
            <h2
              id="personal-playlist-title"
              className="text-sm font-semibold text-gray-100 sm:text-base"
            >
              Minha Playlist · YouTube Offline
            </h2>
            <p className="mt-0.5 text-xs text-gray-400">
              Prioriza Opus original (~160 kbps · 48 kHz) sem reconversão e libera
              256 kbps (Opus/M4A) automaticamente se sua conta YouTube Premium
              estiver conectada.
            </p>
          </div>
        </div>

        {androidBridge.updateYoutubeDownloaderEngine && (
          <button
            type="button"
            disabled={status.busy}
            onClick={handleUpdateEngine}
            className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border border-studio-border bg-studio-bg px-3 text-xs font-medium text-gray-200 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:opacity-45"
          >
            <RefreshCw
              className={`h-3.5 w-3.5 ${status.stage === 'UPDATING_ENGINE' ? 'animate-spin' : ''}`}
              aria-hidden="true"
            />
            <span>Atualizar motor</span>
          </button>
        )}
      </div>

      {androidBridge.getYouTubeAccountStatusJson && (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-studio-border bg-studio-bg/70 px-3 py-2 text-xs">
          {accountStatus.loggedIn ? (
            <>
              <span className="font-medium text-emerald-200">
                Conta YouTube conectada · Tenta 256 kbps (Premium) automaticamente
              </span>
              {androidBridge.setUseYouTubeAccountForDownloads && (
                <label className="inline-flex min-h-[36px] cursor-pointer items-center gap-2 text-gray-200">
                  <input
                    type="checkbox"
                    checked={accountStatus.useAccount}
                    onChange={(e) => {
                      androidBridge.setUseYouTubeAccountForDownloads?.(e.target.checked);
                      refreshFromBridge();
                    }}
                    className="h-4 w-4 accent-violet-500"
                  />
                  <span>Usar conta nos downloads</span>
                </label>
              )}
            </>
          ) : (
            <>
              <span className="text-gray-300">
                Modo gratuito (Opus ~160 kbps) · Para liberar 256 kbps com YouTube
                Premium, entre na sua conta na aba YouTube.
              </span>
              {androidBridge.switchTab && (
                <button
                  type="button"
                  onClick={() => androidBridge.switchTab?.('youtube')}
                  className="inline-flex min-h-[40px] items-center rounded-xl border border-violet-500/50 bg-violet-500/15 px-3 text-xs font-semibold text-violet-100 transition hover:bg-violet-500/25 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                >
                  Entrar no YouTube
                </button>
              )}
            </>
          )}
        </div>
      )}

      <form onSubmit={handleDownloadSubmit} className="flex flex-col gap-2 sm:flex-row">
        <input
          type="url"
          value={urlInput}
          onChange={(e) => {
            setUrlInput(e.target.value);
            if (localError) setLocalError(null);
          }}
          disabled={status.busy}
          aria-label="Link do vídeo do YouTube"
          placeholder="Cole o link do YouTube ou YT Music..."
          className="min-h-[44px] flex-1 rounded-xl border border-studio-border bg-studio-bg px-3 text-sm text-gray-100 placeholder:text-gray-500 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500 disabled:opacity-60"
        />

        {status.busy ? (
          <button
            type="button"
            onClick={handleCancel}
            className="inline-flex min-h-[44px] items-center justify-center gap-2 rounded-xl border border-rose-500/50 bg-rose-500/15 px-4 text-sm font-semibold text-rose-100 transition hover:bg-rose-500/25 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-400"
          >
            <X className="h-4 w-4" aria-hidden="true" />
            <span>Cancelar</span>
          </button>
        ) : (
          <button
            type="submit"
            className="inline-flex min-h-[44px] items-center justify-center gap-2 rounded-xl bg-violet-600 px-4 text-sm font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
          >
            <Download className="h-4 w-4" aria-hidden="true" />
            <span>Baixar áudio</span>
          </button>
        )}
      </form>

      {showStatusBanner && (
        <div
          role={isErrorBanner ? 'alert' : 'status'}
          aria-live="polite"
          className={`space-y-2 rounded-xl border px-3.5 py-2.5 text-xs ${
            isErrorBanner
              ? 'border-rose-500/40 bg-rose-500/10 text-rose-200'
              : status.stage === 'DONE'
                ? 'border-emerald-500/40 bg-emerald-500/10 text-emerald-200'
                : 'border-violet-500/40 bg-violet-500/10 text-violet-100'
          }`}
        >
          <div className="flex items-center justify-between gap-2">
            <span>{localError ?? status.message}</span>
            {status.busy && status.progressPercent > 0 && (
              <span className="shrink-0 font-semibold">{status.progressPercent}%</span>
            )}
          </div>
          {status.busy && (
            <div className="h-1.5 w-full overflow-hidden rounded-full bg-black/30">
              <div
                className="h-full rounded-full bg-violet-400 transition-all duration-200"
                style={{
                  width: `${Math.max(8, status.progressPercent)}%`,
                }}
              />
            </div>
          )}
        </div>
      )}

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
              const sizeText = formatSizeMb(track.sizeBytes);
              const channelLabel = track.author ? `Canal: ${track.author}` : 'YouTube';
              const formatLabel = formatAudioFormatLabel(track.fileName);
              const isHighBitrate = track.audioBitrateKbps >= 200;
              const bitrateLabel =
                track.audioBitrateKbps > 0
                  ? `${track.audioBitrateKbps} kbps${isHighBitrate ? ' ★' : ''}`
                  : null;
              const metaParts = [
                formatLabel,
                bitrateLabel,
                formatDuration(track.durationSeconds),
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
