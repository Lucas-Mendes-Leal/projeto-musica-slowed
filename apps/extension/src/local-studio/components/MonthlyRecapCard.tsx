import {
  Calendar,
  ChevronLeft,
  ChevronRight,
  Clock,
  Download,
  Share2,
  ShieldCheck,
  Sparkles,
  UserRound,
} from 'lucide-react';
import { useEffect, useMemo, useRef, useState } from 'react';
import {
  savePngWithFallback,
  sharePngWithFallback,
  type MonthlyHistorySnapshot,
  type PersonalPlaylistTrack,
  type SlowCoreAndroidBridge,
} from '../../android/androidBridge';
import {
  RECAP_CANVAS_HEIGHT,
  RECAP_CANVAS_WIDTH,
  computeMonthlyRecap,
  exportMonthlyRecapPngBase64,
  formatDurationPtBr,
  listAvailableRecapMonths,
  renderMonthlyRecapCanvas,
} from '../monthlyRecap';

export interface MonthlyRecapCardProps {
  readonly snapshot: MonthlyHistorySnapshot;
  readonly tracks: readonly PersonalPlaylistTrack[];
  readonly bridge?: SlowCoreAndroidBridge | null;
  readonly nowMs?: number;
}

export function MonthlyRecapCard({
  snapshot,
  tracks,
  bridge,
  nowMs,
}: MonthlyRecapCardProps) {
  const availableMonths = useMemo(
    () => listAvailableRecapMonths(snapshot, nowMs),
    [snapshot, nowMs],
  );
  const [selectedMonth, setSelectedMonth] = useState<string>(
    () => availableMonths[0] ?? '',
  );

  useEffect(() => {
    if (availableMonths.length === 0) return;
    if (!availableMonths.includes(selectedMonth)) {
      setSelectedMonth(availableMonths[0]!);
    }
  }, [availableMonths, selectedMonth]);

  const activeMonth = availableMonths.includes(selectedMonth)
    ? selectedMonth
    : (availableMonths[0] ?? '');

  const monthIndex = availableMonths.indexOf(activeMonth);
  const canGoNewer = monthIndex > 0;
  const canGoOlder = monthIndex >= 0 && monthIndex < availableMonths.length - 1;

  const summary = useMemo(
    () => computeMonthlyRecap(snapshot, activeMonth, tracks),
    [snapshot, activeMonth, tracks],
  );

  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [actionStatus, setActionStatus] = useState<string | null>(null);
  const [sharing, setSharing] = useState(false);

  useEffect(() => {
    if (!canvasRef.current || !summary.hasData) return;
    renderMonthlyRecapCanvas(canvasRef.current, summary);
  }, [summary]);

  function handleSaveImage() {
    setActionStatus(null);
    const rendered = exportMonthlyRecapPngBase64(summary, () =>
      document.createElement('canvas'),
    );
    if (!rendered.ok || !rendered.base64) {
      setActionStatus(rendered.error ?? 'Não foi possível gerar a imagem.');
      return;
    }
    const mode = savePngWithFallback(
      rendered.base64,
      rendered.fileName,
      undefined,
      bridge ?? undefined,
    );
    if (mode === 'android') {
      setActionStatus(`Imagem salva na Galeria (${rendered.fileName}).`);
    } else if (mode === 'browser') {
      setActionStatus(`Download da imagem iniciado (${rendered.fileName}).`);
    } else {
      setActionStatus('Não foi possível salvar a imagem no aparelho.');
    }
  }

  async function handleShareImage() {
    setActionStatus(null);
    setSharing(true);
    try {
      const rendered = exportMonthlyRecapPngBase64(summary, () =>
        document.createElement('canvas'),
      );
      if (!rendered.ok || !rendered.base64) {
        setActionStatus(rendered.error ?? 'Não foi possível gerar a imagem.');
        return;
      }
      const mode = await sharePngWithFallback(
        rendered.base64,
        rendered.fileName,
        `Minha retrospectiva de ${summary.monthLabel} no SlowCore Studio`,
        undefined,
        bridge ?? undefined,
      );
      if (mode === 'android' || mode === 'web-share') {
        setActionStatus('Imagem pronta para compartilhar.');
      } else if (mode === 'browser-download') {
        setActionStatus(`Imagem baixada para compartilhar (${rendered.fileName}).`);
      } else {
        setActionStatus('Não foi possível compartilhar a imagem.');
      }
    } finally {
      setSharing(false);
    }
  }

  return (
    <div className="space-y-4" aria-label="Retrospectiva do mês">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="min-w-0 space-y-0.5">
          <h3 className="text-sm font-semibold text-gray-100">{summary.monthLabel}</h3>
          <p className="inline-flex items-center gap-1.5 text-[11px] text-gray-400">
            <ShieldCheck className="h-3.5 w-3.5 shrink-0 text-emerald-400" aria-hidden="true" />
            <span>
              {summary.trackingStartedLabelPtBr
                ? `Contando no aparelho desde ${summary.trackingStartedLabelPtBr} · Nada é enviado`
                : 'Só conta a partir do dia em que o histórico existir · Nada é enviado'}
            </span>
          </p>
        </div>

        <div className="flex items-center gap-1.5" role="group" aria-label="Escolher mês">
          <button
            type="button"
            disabled={!canGoOlder}
            onClick={() => {
              if (canGoOlder) {
                setSelectedMonth(availableMonths[monthIndex + 1]!);
                setActionStatus(null);
              }
            }}
            aria-label="Mês anterior"
            className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-200 transition hover:border-violet-500/50 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-40"
          >
            <ChevronLeft className="h-4 w-4" aria-hidden="true" />
          </button>
          <button
            type="button"
            disabled={!canGoNewer}
            onClick={() => {
              if (canGoNewer) {
                setSelectedMonth(availableMonths[monthIndex - 1]!);
                setActionStatus(null);
              }
            }}
            aria-label="Próximo mês"
            className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-200 transition hover:border-violet-500/50 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-40"
          >
            <ChevronRight className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
      </div>

      {!summary.hasData ? (
        <div className="rounded-xl border border-studio-border/80 bg-studio-bg/60 p-4 text-xs text-gray-300">
          Ainda não há reprodução registrada em <strong>{summary.monthLabel}</strong>. Toque suas
          músicas salvas com seus efeitos favoritos para montar a retrospectiva no aparelho.
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-4 lg:grid-cols-[1fr_auto]">
          <div className="space-y-3">
            <div className="grid grid-cols-2 gap-2.5">
              <div className="rounded-xl border border-studio-border bg-studio-bg/80 p-3">
                <p className="inline-flex items-center gap-1 text-[11px] font-medium text-gray-400">
                  <Clock className="h-3.5 w-3.5 text-violet-300" aria-hidden="true" />
                  <span>Tempo ouvido</span>
                </p>
                <p className="mt-1 text-base font-bold text-violet-200">
                  {formatDurationPtBr(summary.totalListenedSeconds)}
                </p>
                <p className="mt-0.5 text-[11px] text-gray-400">
                  {summary.uniqueDaysCount} dia(s) com música
                </p>
              </div>

              <div className="rounded-xl border border-studio-border bg-studio-bg/80 p-3">
                <p className="inline-flex items-center gap-1 text-[11px] font-medium text-gray-400">
                  <UserRound className="h-3.5 w-3.5 text-cyan-300" aria-hidden="true" />
                  <span>Músicas e artistas</span>
                </p>
                <p className="mt-1 text-base font-bold text-cyan-200">
                  {summary.uniqueTracksCount} música(s)
                </p>
                <p className="mt-0.5 text-[11px] text-gray-400">
                  {summary.uniqueArtistsCount} artista(s) · {summary.totalPlays}x completas
                </p>
              </div>

              <div className="rounded-xl border border-studio-border bg-studio-bg/80 p-3">
                <p className="inline-flex items-center gap-1 text-[11px] font-medium text-gray-400">
                  <Sparkles className="h-3.5 w-3.5 text-pink-300" aria-hidden="true" />
                  <span>Efeito favorito</span>
                </p>
                <p className="mt-1 truncate text-sm font-bold text-pink-200">
                  {summary.favoriteEffect?.effectLabel ?? '—'}
                </p>
                <p className="mt-0.5 text-[11px] text-gray-400">
                  {summary.favoriteEffect
                    ? `${summary.favoriteEffect.sharePercent}% (${formatDurationPtBr(summary.favoriteEffect.listenedSeconds)})`
                    : 'Sem efeito'}
                </p>
              </div>

              <div className="rounded-xl border border-studio-border bg-studio-bg/80 p-3">
                <p className="inline-flex items-center gap-1 text-[11px] font-medium text-gray-400">
                  <Calendar className="h-3.5 w-3.5 text-emerald-300" aria-hidden="true" />
                  <span>Dia em que mais ouviu</span>
                </p>
                <p className="mt-1 text-sm font-bold text-emerald-200">
                  {summary.peakDay?.labelPtBr ?? '—'}
                </p>
                <p className="mt-0.5 text-[11px] text-gray-400">
                  {summary.peakDay ? formatDurationPtBr(summary.peakDay.listenedSeconds) : '—'}
                </p>
              </div>
            </div>

            <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
              <div className="rounded-xl border border-studio-border bg-studio-bg/70 p-3">
                <p className="text-[11px] font-semibold uppercase tracking-wide text-violet-300">
                  Músicas mais ouvidas
                </p>
                <ol className="mt-2 space-y-1.5 text-xs">
                  {summary.topTracks.slice(0, 3).map((item, idx) => (
                    <li
                      key={item.trackId}
                      className="flex items-center justify-between gap-2 text-gray-200"
                    >
                      <span className="truncate">
                        <strong className="text-violet-300">{idx + 1}.</strong> {item.title}
                      </span>
                      <span className="shrink-0 text-[11px] text-cyan-300">
                        {formatDurationPtBr(item.listenedSeconds)}
                      </span>
                    </li>
                  ))}
                </ol>
              </div>

              <div className="rounded-xl border border-studio-border bg-studio-bg/70 p-3">
                <p className="text-[11px] font-semibold uppercase tracking-wide text-cyan-300">
                  Artistas mais ouvidos
                </p>
                <ol className="mt-2 space-y-1.5 text-xs">
                  {summary.topArtists.slice(0, 3).map((item, idx) => (
                    <li
                      key={item.artistName}
                      className="flex items-center justify-between gap-2 text-gray-200"
                    >
                      <span className="truncate">
                        <strong className="text-cyan-300">{idx + 1}.</strong> {item.artistName}
                      </span>
                      <span className="shrink-0 text-[11px] text-violet-300">
                        {formatDurationPtBr(item.listenedSeconds)}
                      </span>
                    </li>
                  ))}
                </ol>
              </div>
            </div>
          </div>

          <div className="flex flex-col items-center gap-2">
            <canvas
              ref={canvasRef}
              width={RECAP_CANVAS_WIDTH}
              height={RECAP_CANVAS_HEIGHT}
              aria-label={`Cartão visual da retrospectiva de ${summary.monthLabel}`}
              className="aspect-[4/5] w-48 rounded-xl border border-studio-border bg-studio-bg shadow-lg sm:w-52"
            />
          </div>
        </div>
      )}

      <div className="flex flex-wrap items-center gap-2">
        <button
          type="button"
          disabled={!summary.hasData}
          onClick={handleSaveImage}
          className="inline-flex min-h-[44px] items-center gap-2 rounded-xl bg-violet-600 px-4 text-xs font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:cursor-not-allowed disabled:opacity-40"
        >
          <Download className="h-4 w-4" aria-hidden="true" />
          <span>Salvar imagem</span>
        </button>

        <button
          type="button"
          disabled={!summary.hasData || sharing}
          onClick={handleShareImage}
          className="inline-flex min-h-[44px] items-center gap-2 rounded-xl border border-studio-border bg-studio-bg px-4 text-xs font-semibold text-gray-100 transition hover:border-cyan-400/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 disabled:cursor-not-allowed disabled:opacity-40"
        >
          <Share2 className="h-4 w-4" aria-hidden="true" />
          <span>{sharing ? 'Preparando…' : 'Compartilhar'}</span>
        </button>

        {actionStatus && (
          <p role="status" aria-live="polite" className="text-xs text-emerald-300">
            {actionStatus}
          </p>
        )}
      </div>
    </div>
  );
}
