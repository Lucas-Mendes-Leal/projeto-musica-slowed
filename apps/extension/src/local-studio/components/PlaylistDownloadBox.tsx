import { Download, ListMusic, ListPlus, Music, RefreshCw, X } from 'lucide-react';
import { useEffect, useState, type FormEvent } from 'react';
import type {
  PersonalPlaylistTrack,
  SlowCoreAndroidBridge,
  YouTubeAccountStatus,
  YoutubeDownloadStatus,
} from '../../android/androidBridge';

export function formatTrackDuration(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds <= 0) return '--:--';
  const total = Math.round(seconds);
  const mins = Math.floor(total / 60);
  const secs = total % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

export function formatTrackSizeMb(sizeBytes: number): string {
  if (!Number.isFinite(sizeBytes) || sizeBytes <= 0) return '';
  const mb = sizeBytes / (1024 * 1024);
  return `${mb.toFixed(1)} MB`;
}

export function formatTrackFormatLabel(fileName: string): string {
  const match = /\.([A-Za-z0-9]{2,5})$/.exec(fileName);
  return match ? match[1]!.toUpperCase() : 'M4A';
}

export function resolveTrackCoverUrl(track: PersonalPlaylistTrack): string {
  if (track.thumbnailUrl) return track.thumbnailUrl;
  if (track.videoId) return `https://i.ytimg.com/vi/${track.videoId}/hqdefault.jpg`;
  return '';
}

/** Normaliza texto para busca sem diferenciar maiúsculas nem acentos. */
export function normalizePlaylistSearch(value: string): string {
  return value
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .trim();
}

export function TrackThumbnail({
  track,
  sizeClassName = 'h-12 w-12',
}: {
  readonly track: PersonalPlaylistTrack;
  readonly sizeClassName?: string;
}) {
  const [failed, setFailed] = useState(false);
  const coverUrl = resolveTrackCoverUrl(track);

  useEffect(() => {
    setFailed(false);
  }, [coverUrl]);

  if (!coverUrl || failed) {
    return (
      <div
        className={`flex ${sizeClassName} shrink-0 items-center justify-center rounded-lg border border-studio-border bg-studio-bg text-violet-300`}
      >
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
      className={`${sizeClassName} shrink-0 rounded-lg border border-studio-border bg-studio-bg object-cover`}
    />
  );
}

interface PlaylistDownloadBoxProps {
  readonly bridge: SlowCoreAndroidBridge;
  readonly status: YoutubeDownloadStatus;
  readonly accountStatus: YouTubeAccountStatus;
  readonly headingId?: string;
  readonly title?: string;
  readonly subtitle?: string;
  readonly onRefresh: () => void;
}

/** Formulário de download por link do YouTube + status da conta e progresso (APK Android). */
export function PlaylistDownloadBox({
  bridge,
  status,
  accountStatus,
  headingId = 'playlist-download-title',
  title = 'Baixar por link',
  subtitle = 'Prioriza Opus original (~160 kbps · 48 kHz) sem reconversão e libera 256 kbps (Opus/M4A) automaticamente se sua conta YouTube Premium estiver conectada.',
  onRefresh,
}: PlaylistDownloadBoxProps) {
  const [urlInput, setUrlInput] = useState('');
  const [localError, setLocalError] = useState<string | null>(null);

  function handleDownloadSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!bridge.startYoutubeAudioDownload) return;
    const trimmed = urlInput.trim();
    if (!trimmed) {
      setLocalError('Cole um link de vídeo do YouTube ou YouTube Music.');
      return;
    }
    setLocalError(null);
    const started = bridge.startYoutubeAudioDownload(trimmed, '');
    onRefresh();
    if (started) {
      setUrlInput('');
    }
  }

  function handleCancel() {
    bridge.cancelYoutubeAudioDownload?.();
    onRefresh();
  }

  function handleUpdateEngine() {
    setLocalError(null);
    bridge.updateYoutubeDownloaderEngine?.();
    onRefresh();
  }

  const showStatusBanner =
    localError !== null || (status.stage !== 'IDLE' && status.message.length > 0);
  const isErrorBanner = localError !== null || status.stage === 'ERROR';
  const canAddToPlaylist =
    localError === null &&
    status.stage === 'DONE' &&
    Boolean(status.trackId) &&
    typeof bridge.openAddToPlaylistDialog === 'function';

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex items-start gap-3">
          <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-violet-500/15 text-violet-300">
            <ListMusic className="h-5 w-5" aria-hidden="true" />
          </div>
          <div>
            <h2
              id={headingId}
              className="text-sm font-semibold text-gray-100 sm:text-base"
            >
              {title}
            </h2>
            <p className="mt-0.5 text-xs text-gray-400">{subtitle}</p>
          </div>
        </div>

        {bridge.updateYoutubeDownloaderEngine && (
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

      {bridge.getYouTubeAccountStatusJson && (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-studio-border bg-studio-bg/70 px-3 py-2 text-xs">
          {accountStatus.loggedIn ? (
            <>
              <span className="font-medium text-emerald-200">
                Conta YouTube conectada · Tenta 256 kbps (Premium) automaticamente
              </span>
              {bridge.setUseYouTubeAccountForDownloads && (
                <label className="inline-flex min-h-[36px] cursor-pointer items-center gap-2 text-gray-200">
                  <input
                    type="checkbox"
                    checked={accountStatus.useAccount}
                    onChange={(e) => {
                      bridge.setUseYouTubeAccountForDownloads?.(e.target.checked);
                      onRefresh();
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
              {bridge.switchTab && (
                <button
                  type="button"
                  onClick={() => bridge.switchTab?.('youtube')}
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
          {canAddToPlaylist && (
            <div className="pt-1">
              <button
                type="button"
                onClick={() => bridge.openAddToPlaylistDialog?.(status.trackId!)}
                className="inline-flex min-h-[40px] items-center gap-1.5 rounded-xl border border-emerald-400/50 bg-emerald-500/20 px-3 text-xs font-semibold text-emerald-100 transition hover:bg-emerald-500/30 focus:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400"
              >
                <ListPlus className="h-4 w-4" aria-hidden="true" />
                <span>Adicionar a uma playlist</span>
              </button>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
