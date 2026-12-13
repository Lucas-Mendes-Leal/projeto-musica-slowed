import { Disc3, History, Music, Play, Radio, RefreshCw, Sparkles, Trash2 } from 'lucide-react';
import { useMemo, useState } from 'react';
import type {
  ChannelReleaseItem,
  ChannelReleasesSnapshot,
  ListenAgainItem,
  ListenAgainSnapshot,
  PersonalPlaylistTrack,
} from '../../android/androidBridge';
import { TrackThumbnail, formatTrackDuration } from './PlaylistDownloadBox';

const INITIAL_VISIBLE_COUNT = 6;
const DAY_MS = 24 * 60 * 60 * 1000;

type DiscoverTab = 'listen-again' | 'releases';

export interface DiscoverSectionProps {
  readonly snapshot: ListenAgainSnapshot;
  readonly releases?: ChannelReleasesSnapshot;
  readonly releasesSupported?: boolean;
  readonly busy: boolean;
  readonly onPlayTrack: (tracks: readonly PersonalPlaylistTrack[], startIndex: number) => void;
  readonly onOpenRadio?: (track: PersonalPlaylistTrack) => void;
  readonly onClearHistory: () => boolean;
  readonly onOpenRelease?: (release: ChannelReleaseItem) => void;
  readonly onRefreshReleases?: (force: boolean) => boolean;
}

function formatOfflineUpdatedAt(updatedAtMs: number): string {
  if (!Number.isFinite(updatedAtMs) || updatedAtMs <= 0) {
    return 'Atualizado offline agora';
  }
  try {
    const formatted = new Intl.DateTimeFormat('pt-BR', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    }).format(new Date(updatedAtMs));
    return `Atualizado offline em ${formatted}`;
  } catch {
    return 'Atualizado offline no aparelho';
  }
}

function formatItemRecencyLabel(item: ListenAgainItem, referenceNowMs: number): string {
  if (item.neverPlayed || item.playCount <= 0) {
    return 'Nunca tocada';
  }
  const now = referenceNowMs > 0 ? referenceNowMs : Date.now();
  const days = Math.max(14, Math.floor(Math.max(0, now - item.lastPlayedAtMs) / DAY_MS));
  const playsText = item.playCount === 1 ? '1x antes' : `${item.playCount}x antes`;
  return `há ${days} dias · ${playsText}`;
}

function formatReleasePublishedLabel(publishedAtMs: number, referenceNowMs: number): string {
  if (!Number.isFinite(publishedAtMs) || publishedAtMs <= 0) {
    return 'Novo envio';
  }
  const now = referenceNowMs > 0 ? referenceNowMs : Date.now();
  const diffDays = Math.floor(Math.max(0, now - publishedAtMs) / DAY_MS);
  if (diffDays <= 0) return 'Hoje';
  if (diffDays === 1) return 'Ontem';
  if (diffDays < 30) return `há ${diffDays} dias`;
  const months = Math.max(1, Math.floor(diffDays / 30));
  return months === 1 ? 'há 1 mês' : `há ${months} meses`;
}

export function DiscoverSection({
  snapshot,
  releases,
  releasesSupported = false,
  busy,
  onPlayTrack,
  onOpenRadio,
  onClearHistory,
  onOpenRelease,
  onRefreshReleases,
}: DiscoverSectionProps) {
  const hasListenAgain = snapshot.tracks.length > 0 || snapshot.totalHistoryCount > 0;
  const [tab, setTab] = useState<DiscoverTab>(() =>
    hasListenAgain || !releasesSupported ? 'listen-again' : 'releases',
  );
  const [expandedListenAgain, setExpandedListenAgain] = useState(false);
  const [expandedReleases, setExpandedReleases] = useState(false);
  const [confirmClear, setConfirmClear] = useState(false);

  const effectiveTab: DiscoverTab = !releasesSupported
    ? 'listen-again'
    : !hasListenAgain
      ? 'releases'
      : tab;

  const orderedTracks = useMemo(
    () => snapshot.tracks.map((entry) => entry.track),
    [snapshot.tracks],
  );

  const visibleItems = expandedListenAgain
    ? snapshot.tracks
    : snapshot.tracks.slice(0, INITIAL_VISIBLE_COUNT);
  const hasMoreListenAgain = snapshot.tracks.length > INITIAL_VISIBLE_COUNT;

  const releaseItems = releases?.items ?? [];
  const visibleReleases = expandedReleases
    ? releaseItems
    : releaseItems.slice(0, INITIAL_VISIBLE_COUNT);
  const hasMoreReleases = releaseItems.length > INITIAL_VISIBLE_COUNT;

  const sectionLabel =
    effectiveTab === 'releases' ? 'Descobrir — Lançamentos' : 'Descobrir — Ouvir de novo';
  const sectionHeading =
    effectiveTab === 'releases' ? 'Descobrir · Lançamentos' : 'Descobrir · Ouvir de novo';

  return (
    <section
      aria-label={sectionLabel}
      className="space-y-3 rounded-2xl border border-studio-border bg-studio-card p-4"
    >
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="min-w-0 space-y-1">
          <div className="flex items-center gap-2">
            {effectiveTab === 'releases' ? (
              <Disc3 className="h-4 w-4 shrink-0 text-violet-400" aria-hidden="true" />
            ) : (
              <Sparkles className="h-4 w-4 shrink-0 text-violet-400" aria-hidden="true" />
            )}
            <h2 className="text-sm font-semibold text-gray-100">{sectionHeading}</h2>
          </div>

          {effectiveTab === 'releases' ? (
            <p className="text-xs text-gray-400">
              {releases && releases.updatedAtMs > 0
                ? `${formatOfflineUpdatedAt(releases.updatedAtMs)} · tocar abre no YT Music com o efeito atual`
                : 'Ainda não atualizado · precisa de internet na primeira vez para ler seus canais'}
            </p>
          ) : (
            <p className="text-xs text-gray-400">
              {formatOfflineUpdatedAt(snapshot.updatedAtMs)} · histórico guardado só neste aparelho
            </p>
          )}
        </div>

        {effectiveTab === 'listen-again' && snapshot.totalHistoryCount > 0 && (
          <div className="flex items-center gap-2">
            {confirmClear ? (
              <>
                <button
                  type="button"
                  onClick={() => {
                    onClearHistory();
                    setConfirmClear(false);
                  }}
                  className="min-h-[44px] rounded-xl bg-red-600/90 px-3 text-xs font-semibold text-white transition hover:bg-red-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-red-400"
                >
                  Confirmar limpeza
                </button>
                <button
                  type="button"
                  onClick={() => setConfirmClear(false)}
                  className="min-h-[44px] rounded-xl border border-studio-border px-3 text-xs font-medium text-gray-300 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                >
                  Cancelar
                </button>
              </>
            ) : (
              <button
                type="button"
                onClick={() => setConfirmClear(true)}
                className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border border-studio-border px-3 text-xs font-medium text-gray-300 transition hover:border-red-500/40 hover:text-red-300 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
              >
                <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Limpar histórico</span>
              </button>
            )}
          </div>
        )}

        {effectiveTab === 'releases' && onRefreshReleases && (
          <button
            type="button"
            disabled={Boolean(releases?.refreshing)}
            onClick={() => onRefreshReleases(true)}
            aria-label="Atualizar lançamentos"
            className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border border-studio-border px-3 text-xs font-medium text-gray-200 transition hover:border-violet-500/50 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-50"
          >
            <RefreshCw
              className={`h-3.5 w-3.5 ${releases?.refreshing ? 'animate-spin' : ''}`}
              aria-hidden="true"
            />
            <span>{releases?.refreshing ? 'Atualizando…' : 'Atualizar'}</span>
          </button>
        )}
      </div>

      {releasesSupported && hasListenAgain && (
        <div className="flex flex-wrap gap-2" role="group" aria-label="Abas de descoberta">
          <button
            type="button"
            aria-pressed={effectiveTab === 'listen-again'}
            onClick={() => setTab('listen-again')}
            className={`min-h-[44px] rounded-xl px-3.5 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
              effectiveTab === 'listen-again'
                ? 'bg-violet-600 text-white'
                : 'border border-studio-border bg-studio-bg text-gray-300 hover:text-white'
            }`}
          >
            Ouvir de novo ({snapshot.tracks.length})
          </button>
          <button
            type="button"
            aria-pressed={effectiveTab === 'releases'}
            onClick={() => setTab('releases')}
            className={`min-h-[44px] rounded-xl px-3.5 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
              effectiveTab === 'releases'
                ? 'bg-violet-600 text-white'
                : 'border border-studio-border bg-studio-bg text-gray-300 hover:text-white'
            }`}
          >
            Lançamentos{releaseItems.length > 0 ? ` (${releaseItems.length})` : ''}
          </button>
        </div>
      )}

      {effectiveTab === 'listen-again' ? (
        <>
          {snapshot.tracks.length === 0 ? (
            <div className="flex items-center gap-2.5 rounded-xl border border-studio-border/80 bg-studio-bg/60 p-3 text-xs text-gray-400">
              <History className="h-4 w-4 shrink-0 text-gray-500" aria-hidden="true" />
              <span>
                Você já ouviu todas as músicas salvas nos últimos {snapshot.staleDays} dias. Quando
                uma faixa ficar parada ou você baixar novas músicas, ela aparece aqui.
              </span>
            </div>
          ) : (
            <ul className="space-y-2" aria-label="Músicas para ouvir de novo">
              {visibleItems.map((item, idx) => {
                const durationText = formatTrackDuration(item.track.durationSeconds);
                const recencyText = formatItemRecencyLabel(item, snapshot.updatedAtMs);
                return (
                  <li
                    key={item.track.id}
                    className="flex items-center justify-between gap-2 rounded-xl border border-studio-border/80 bg-studio-bg/60 p-2.5"
                  >
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => onPlayTrack(orderedTracks, idx)}
                      aria-label={`Ouvir de novo ${item.track.title}`}
                      className="flex min-h-[44px] min-w-0 flex-1 items-center gap-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-45"
                    >
                      <TrackThumbnail track={item.track} sizeClassName="h-11 w-11" />
                      <div className="min-w-0 flex-1">
                        <p className="truncate text-sm font-medium text-gray-100">
                          {item.track.title}
                        </p>
                        <p className="truncate text-xs text-gray-400">
                          {item.track.author ? `${item.track.author} · ` : ''}
                          {recencyText}
                          {durationText ? ` · ${durationText}` : ''}
                        </p>
                      </div>
                    </button>

                    <div className="flex shrink-0 items-center gap-1.5">
                      {onOpenRadio && (
                        <button
                          type="button"
                          onClick={() => onOpenRadio(item.track)}
                          aria-label={`Rádio de ${item.track.title}`}
                          title="Abrir rádio no YouTube Music"
                          className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border text-gray-300 transition hover:border-violet-500/50 hover:text-violet-200 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                        >
                          <Radio className="h-4 w-4" aria-hidden="true" />
                        </button>
                      )}
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => onPlayTrack(orderedTracks, idx)}
                        aria-label={`Tocar ${item.track.title}`}
                        className="inline-flex h-11 w-11 items-center justify-center rounded-xl bg-violet-600 text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-40"
                      >
                        <Play className="h-4 w-4" aria-hidden="true" />
                      </button>
                    </div>
                  </li>
                );
              })}
            </ul>
          )}

          {hasMoreListenAgain && (
            <button
              type="button"
              onClick={() => setExpandedListenAgain((prev) => !prev)}
              className="min-h-[44px] w-full rounded-xl border border-studio-border text-xs font-medium text-gray-300 transition hover:border-violet-500/40 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
            >
              {expandedListenAgain
                ? 'Mostrar menos'
                : `Ver mais (${snapshot.tracks.length - INITIAL_VISIBLE_COUNT})`}
            </button>
          )}
        </>
      ) : (
        <>
          {releaseItems.length === 0 ? (
            <div className="flex items-center gap-2.5 rounded-xl border border-studio-border/80 bg-studio-bg/60 p-3 text-xs text-gray-400">
              <Disc3 className="h-4 w-4 shrink-0 text-gray-500" aria-hidden="true" />
              <span>
                {releases && releases.updatedAtMs > 0
                  ? 'Nenhum lançamento novo encontrado fora das músicas que você já baixou.'
                  : 'Toque em Atualizar com internet para buscar os últimos lançamentos dos canais das suas músicas.'}
              </span>
            </div>
          ) : (
            <ul className="space-y-2" aria-label="Lançamentos dos canais">
              {visibleReleases.map((item) => {
                const whenText = formatReleasePublishedLabel(
                  item.publishedAtMs,
                  releases?.updatedAtMs ?? 0,
                );
                return (
                  <li
                    key={item.videoId}
                    className="flex items-center justify-between gap-2 rounded-xl border border-studio-border/80 bg-studio-bg/60 p-2.5"
                  >
                    <button
                      type="button"
                      onClick={() => onOpenRelease?.(item)}
                      aria-label={`Abrir lançamento ${item.title}`}
                      className="flex min-h-[44px] min-w-0 flex-1 items-center gap-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                    >
                      {item.thumbnailUrl ? (
                        <img
                          src={item.thumbnailUrl}
                          alt={`Capa de ${item.title}`}
                          loading="lazy"
                          className="h-11 w-11 shrink-0 rounded-lg border border-studio-border bg-studio-bg object-cover"
                        />
                      ) : (
                        <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-lg border border-studio-border bg-studio-bg text-violet-300">
                          <Music className="h-4 w-4" aria-hidden="true" />
                        </div>
                      )}
                      <div className="min-w-0 flex-1">
                        <p className="truncate text-sm font-medium text-gray-100">{item.title}</p>
                        <p className="truncate text-xs text-gray-400">
                          {item.channelName ? `${item.channelName} · ` : ''}
                          {whenText}
                        </p>
                      </div>
                    </button>

                    <button
                      type="button"
                      onClick={() => onOpenRelease?.(item)}
                      aria-label={`Ouvir lançamento ${item.title} no YT Music`}
                      title="Abrir no YouTube Music com o efeito atual"
                      className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-violet-600 text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                    >
                      <Play className="h-4 w-4" aria-hidden="true" />
                    </button>
                  </li>
                );
              })}
            </ul>
          )}

          {hasMoreReleases && (
            <button
              type="button"
              onClick={() => setExpandedReleases((prev) => !prev)}
              className="min-h-[44px] w-full rounded-xl border border-studio-border text-xs font-medium text-gray-300 transition hover:border-violet-500/40 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
            >
              {expandedReleases
                ? 'Mostrar menos'
                : `Ver mais (${releaseItems.length - INITIAL_VISIBLE_COUNT})`}
            </button>
          )}
        </>
      )}
    </section>
  );
}
