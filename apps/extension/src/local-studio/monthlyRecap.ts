import {
  EMPTY_MONTHLY_HISTORY_SNAPSHOT,
  parseMonthlyHistoryJson,
  type ListeningBucket,
  type MonthlyHistorySnapshot,
  type PersonalPlaylistTrack,
} from '../android/androidBridge.js';
import { cleanLyricsArtistName, cleanLyricsTrackTitle } from './lyrics.js';

export const RECAP_CANVAS_WIDTH = 1080;
export const RECAP_CANVAS_HEIGHT = 1350;
const MONTHLY_FALLBACK_STORAGE_KEY = 'slowcore.localStudio.monthlyHistory.v1';
const MONTH_KEY_REGEX = /^\d{4}-(0[1-9]|1[0-2])$/;

const MONTH_NAMES_PT_BR = [
  'Janeiro',
  'Fevereiro',
  'Março',
  'Abril',
  'Maio',
  'Junho',
  'Julho',
  'Agosto',
  'Setembro',
  'Outubro',
  'Novembro',
  'Dezembro',
] as const;

export interface RecapTrackRankItem {
  readonly trackId: string;
  readonly title: string;
  readonly author: string;
  readonly listenedSeconds: number;
  readonly playCount: number;
}

export interface RecapArtistRankItem {
  readonly artistName: string;
  readonly listenedSeconds: number;
  readonly playCount: number;
  readonly uniqueTracksCount: number;
}

export interface RecapEffectRankItem {
  readonly effectId: string;
  readonly effectLabel: string;
  readonly listenedSeconds: number;
  readonly playCount: number;
  readonly sharePercent: number;
}

export interface RecapPeakDay {
  readonly dateKey: string;
  readonly labelPtBr: string;
  readonly listenedSeconds: number;
  readonly playCount: number;
}

export interface MonthlyRecapSummary {
  readonly monthKey: string;
  readonly monthLabel: string;
  readonly hasData: boolean;
  readonly trackingStartedDateKey: string | null;
  readonly trackingStartedLabelPtBr: string | null;
  readonly totalListenedSeconds: number;
  readonly totalPlays: number;
  readonly uniqueTracksCount: number;
  readonly uniqueArtistsCount: number;
  readonly uniqueDaysCount: number;
  readonly topTracks: readonly RecapTrackRankItem[];
  readonly topArtists: readonly RecapArtistRankItem[];
  readonly favoriteEffect: RecapEffectRankItem | null;
  readonly effectBreakdown: readonly RecapEffectRankItem[];
  readonly peakDay: RecapPeakDay | null;
}

export interface CanvasRenderResult {
  readonly ok: boolean;
  readonly base64?: string;
  readonly fileName: string;
  readonly error?: string;
}

export function formatLocalDateKey(ms: number): string {
  const d = new Date(ms);
  const year = d.getFullYear();
  const month = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

export function formatLocalMonthKey(ms: number): string {
  return formatLocalDateKey(ms).slice(0, 7);
}

export function formatMonthLabelPtBr(monthKey: string): string {
  if (!MONTH_KEY_REGEX.test(monthKey)) return monthKey;
  const year = Number(monthKey.slice(0, 4));
  const monthIdx = Number(monthKey.slice(5, 7)) - 1;
  const name = MONTH_NAMES_PT_BR[monthIdx] ?? monthKey.slice(5, 7);
  return `${name} de ${year}`;
}

export function formatDatePtBr(dateKey: string): string {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(dateKey)) return dateKey;
  return `${dateKey.slice(8, 10)}/${dateKey.slice(5, 7)}/${dateKey.slice(0, 4)}`;
}

export function formatDurationPtBr(totalSeconds: number): string {
  const safe = Number.isFinite(totalSeconds) ? Math.max(0, Math.round(totalSeconds)) : 0;
  if (safe < 60) {
    return `${safe} s`;
  }
  const totalMinutes = Math.floor(safe / 60);
  const hours = Math.floor(totalMinutes / 60);
  const remMinutes = totalMinutes % 60;
  if (hours <= 0) {
    return `${totalMinutes} min`;
  }
  if (remMinutes === 0) {
    return `${hours} h`;
  }
  return `${hours} h ${remMinutes} min`;
}

function monthKeyToIndex(monthKey: string): number | null {
  if (!MONTH_KEY_REGEX.test(monthKey)) return null;
  const y = Number(monthKey.slice(0, 4));
  const m = Number(monthKey.slice(5, 7));
  return y * 12 + (m - 1);
}

function monthIndexToKey(index: number): string {
  const year = Math.floor(index / 12);
  const month = (index % 12) + 1;
  return `${String(year).padStart(4, '0')}-${String(month).padStart(2, '0')}`;
}

function normalizeFoldKey(text: string): string {
  return text
    .normalize('NFKD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/[^\p{L}\p{N}]+/gu, ' ') // nomes em outros alfabetos não são todos o mesmo artista
    .trim();
}

function resolveCanonicalArtist(
  rawTitle: string,
  rawAuthor: string,
  trackLookup?: PersonalPlaylistTrack,
): { readonly key: string; readonly display: string } {
  const titleSource = rawTitle.trim() || trackLookup?.title.trim() || '';
  const authorSource = rawAuthor.trim() || trackLookup?.author.trim() || '';
  const cleanedTitle = cleanLyricsTrackTitle(titleSource);
  const fromAuthor = cleanLyricsArtistName(authorSource);
  const candidate = (cleanedTitle.inferredArtist || fromAuthor || 'Artista local').trim();
  const display = candidate || 'Artista local';
  const fold = normalizeFoldKey(display) || 'artista local';
  return { key: fold, display };
}

function resolveCanonicalTitle(
  rawTitle: string,
  trackId: string,
  trackLookup?: PersonalPlaylistTrack,
): string {
  const source = rawTitle.trim() || trackLookup?.title.trim() || '';
  if (!source) return trackId;
  const cleaned = cleanLyricsTrackTitle(source);
  return cleaned.title || source;
}

export function listAvailableRecapMonths(
  snapshot: MonthlyHistorySnapshot,
  nowMs: number = Date.now(),
): string[] {
  const currentMonth = formatLocalMonthKey(nowMs);
  const currentIndex = monthKeyToIndex(currentMonth) ?? 0;

  if (snapshot.startedAtMs <= 0 && snapshot.buckets.length === 0) {
    return [currentMonth];
  }

  let minIndex: number | null =
    snapshot.startedAtMs > 0 ? monthKeyToIndex(formatLocalMonthKey(snapshot.startedAtMs)) : null;

  if (minIndex === null) {
    for (const b of snapshot.buckets) {
      const idx = monthKeyToIndex(b.monthKey);
      if (idx !== null && (minIndex === null || idx < minIndex)) {
        minIndex = idx;
      }
    }
  }

  const startIndex = minIndex ?? currentIndex;
  let maxIndex = Math.max(startIndex, currentIndex);
  for (const b of snapshot.buckets) {
    const idx = monthKeyToIndex(b.monthKey);
    if (idx !== null && idx >= startIndex && idx > maxIndex) {
      maxIndex = idx;
    }
  }

  const months: string[] = [];
  for (let idx = maxIndex; idx >= startIndex; idx -= 1) {
    months.push(monthIndexToKey(idx));
  }
  return months;
}

export function computeMonthlyRecap(
  snapshot: MonthlyHistorySnapshot,
  monthKey: string,
  availableTracks: readonly PersonalPlaylistTrack[] = [],
): MonthlyRecapSummary {
  const monthLabel = formatMonthLabelPtBr(monthKey);
  const trackingStartedDateKey =
    snapshot.startedAtMs > 0 ? formatLocalDateKey(snapshot.startedAtMs) : null;
  const trackingStartedLabelPtBr = trackingStartedDateKey
    ? formatDatePtBr(trackingStartedDateKey)
    : null;

  const tracksById = new Map<string, PersonalPlaylistTrack>();
  for (const t of availableTracks) {
    tracksById.set(t.id, t);
  }

  const monthBuckets = snapshot.buckets.filter((b) => {
    if (b.monthKey !== monthKey) return false;
    if (trackingStartedDateKey && b.dateKey < trackingStartedDateKey) {
      return false;
    }
    return b.listenedSeconds > 0 || b.playCount > 0;
  });

  if (monthBuckets.length === 0) {
    return {
      monthKey,
      monthLabel,
      hasData: false,
      trackingStartedDateKey,
      trackingStartedLabelPtBr,
      totalListenedSeconds: 0,
      totalPlays: 0,
      uniqueTracksCount: 0,
      uniqueArtistsCount: 0,
      uniqueDaysCount: 0,
      topTracks: [],
      topArtists: [],
      favoriteEffect: null,
      effectBreakdown: [],
      peakDay: null,
    };
  }

  let totalListenedSeconds = 0;
  let totalPlays = 0;

  const trackAgg = new Map<
    string,
    { title: string; author: string; listenedSeconds: number; playCount: number }
  >();
  const artistAgg = new Map<
    string,
    { display: string; listenedSeconds: number; playCount: number; trackIds: Set<string> }
  >();
  const effectAgg = new Map<
    string,
    { effectLabel: string; listenedSeconds: number; playCount: number }
  >();
  const dayAgg = new Map<string, { listenedSeconds: number; playCount: number }>();

  for (const bucket of monthBuckets) {
    const secs = Math.max(0, Math.round(bucket.listenedSeconds));
    const plays = Math.max(0, Math.round(bucket.playCount));
    totalListenedSeconds += secs;
    totalPlays += plays;

    const lookup = tracksById.get(bucket.trackId);
    const title = resolveCanonicalTitle(bucket.trackTitle, bucket.trackId, lookup);
    const artist = resolveCanonicalArtist(bucket.trackTitle, bucket.trackAuthor, lookup);

    const prevTrack = trackAgg.get(bucket.trackId);
    if (prevTrack) {
      prevTrack.listenedSeconds += secs;
      prevTrack.playCount += plays;
      if (prevTrack.title === bucket.trackId && title !== bucket.trackId) {
        prevTrack.title = title;
      }
      if (prevTrack.author === 'Artista local' && artist.display !== 'Artista local') {
        prevTrack.author = artist.display;
      }
    } else {
      trackAgg.set(bucket.trackId, {
        title,
        author: artist.display,
        listenedSeconds: secs,
        playCount: plays,
      });
    }

    const prevArtist = artistAgg.get(artist.key);
    if (prevArtist) {
      prevArtist.listenedSeconds += secs;
      prevArtist.playCount += plays;
      prevArtist.trackIds.add(bucket.trackId);
      if (artist.display.length > prevArtist.display.length) {
        prevArtist.display = artist.display;
      }
    } else {
      artistAgg.set(artist.key, {
        display: artist.display,
        listenedSeconds: secs,
        playCount: plays,
        trackIds: new Set([bucket.trackId]),
      });
    }

    const effectKey = bucket.effectId || 'original';
    const prevEffect = effectAgg.get(effectKey);
    if (prevEffect) {
      prevEffect.listenedSeconds += secs;
      prevEffect.playCount += plays;
      if (bucket.effectLabel.trim()) {
        prevEffect.effectLabel = bucket.effectLabel.trim();
      }
    } else {
      effectAgg.set(effectKey, {
        effectLabel: bucket.effectLabel.trim() || 'Original (sem efeito)',
        listenedSeconds: secs,
        playCount: plays,
      });
    }

    const prevDay = dayAgg.get(bucket.dateKey);
    if (prevDay) {
      prevDay.listenedSeconds += secs;
      prevDay.playCount += plays;
    } else {
      dayAgg.set(bucket.dateKey, { listenedSeconds: secs, playCount: plays });
    }
  }

  const topTracks: RecapTrackRankItem[] = Array.from(trackAgg.entries())
    .map(([trackId, val]) => ({
      trackId,
      title: val.title,
      author: val.author,
      listenedSeconds: val.listenedSeconds,
      playCount: val.playCount,
    }))
    .sort(
      (a, b) =>
        b.listenedSeconds - a.listenedSeconds ||
        b.playCount - a.playCount ||
        a.title.localeCompare(b.title, 'pt-BR'),
    )
    .slice(0, 5);

  const topArtists: RecapArtistRankItem[] = Array.from(artistAgg.values())
    .map((val) => ({
      artistName: val.display,
      listenedSeconds: val.listenedSeconds,
      playCount: val.playCount,
      uniqueTracksCount: val.trackIds.size,
    }))
    .sort(
      (a, b) =>
        b.listenedSeconds - a.listenedSeconds ||
        b.playCount - a.playCount ||
        a.artistName.localeCompare(b.artistName, 'pt-BR'),
    )
    .slice(0, 5);

  const effectDenominator = totalListenedSeconds > 0 ? totalListenedSeconds : 1;
  const effectBreakdown: RecapEffectRankItem[] = Array.from(effectAgg.entries())
    .map(([effectId, val]) => ({
      effectId,
      effectLabel: val.effectLabel,
      listenedSeconds: val.listenedSeconds,
      playCount: val.playCount,
      sharePercent:
        totalListenedSeconds > 0
          ? Math.round((val.listenedSeconds / effectDenominator) * 100)
          : 0,
    }))
    .sort(
      (a, b) =>
        b.listenedSeconds - a.listenedSeconds ||
        b.playCount - a.playCount ||
        a.effectLabel.localeCompare(b.effectLabel, 'pt-BR'),
    )
    .slice(0, 4);

  const sortedDays = Array.from(dayAgg.entries())
    .map(([dateKey, val]) => ({
      dateKey,
      labelPtBr: formatDatePtBr(dateKey),
      listenedSeconds: val.listenedSeconds,
      playCount: val.playCount,
    }))
    .sort(
      (a, b) =>
        b.listenedSeconds - a.listenedSeconds ||
        b.playCount - a.playCount ||
        b.dateKey.localeCompare(a.dateKey),
    );

  return {
    monthKey,
    monthLabel,
    hasData: totalListenedSeconds > 0 || totalPlays > 0,
    trackingStartedDateKey,
    trackingStartedLabelPtBr,
    totalListenedSeconds,
    totalPlays,
    uniqueTracksCount: trackAgg.size,
    uniqueArtistsCount: artistAgg.size,
    uniqueDaysCount: dayAgg.size,
    topTracks,
    topArtists,
    favoriteEffect: effectBreakdown[0] ?? null,
    effectBreakdown,
    peakDay: sortedDays[0] ?? null,
  };
}

export function loadMonthlyHistoryFallback(): MonthlyHistorySnapshot {
  if (typeof localStorage === 'undefined') return EMPTY_MONTHLY_HISTORY_SNAPSHOT;
  try {
    return parseMonthlyHistoryJson(localStorage.getItem(MONTHLY_FALLBACK_STORAGE_KEY));
  } catch {
    return EMPTY_MONTHLY_HISTORY_SNAPSHOT;
  }
}

export function recordListeningFallback(
  payload: {
    readonly trackId: string;
    readonly title: string;
    readonly author: string;
    readonly effectId: string;
    readonly effectLabel: string;
    readonly listenedSeconds: number;
    readonly incrementPlayCount: boolean;
  },
  nowMs: number = Date.now(),
): MonthlyHistorySnapshot {
  const current = loadMonthlyHistoryFallback();
  const trackId = payload.trackId.trim();
  const secs = Math.max(0, Math.min(3600, Math.round(payload.listenedSeconds)));
  if (!trackId || (secs === 0 && !payload.incrementPlayCount)) {
    return current;
  }

  const safeMs = Math.max(1, Math.round(nowMs));
  const dateKey = formatLocalDateKey(safeMs);
  const monthKey = dateKey.slice(0, 7);
  const effectId = payload.effectId.trim() || 'original';
  const effectLabel = payload.effectLabel.trim() || 'Original (sem efeito)';
  const buckets = [...current.buckets];

  const idx = buckets.findIndex(
    (b) => b.dateKey === dateKey && b.trackId === trackId && b.effectId === effectId,
  );
  if (idx >= 0) {
    const prev = buckets[idx]!;
    buckets[idx] = {
      ...prev,
      trackTitle: payload.title.trim() || prev.trackTitle,
      trackAuthor: payload.author.trim() || prev.trackAuthor,
      effectLabel,
      listenedSeconds: prev.listenedSeconds + secs,
      playCount: prev.playCount + (payload.incrementPlayCount ? 1 : 0),
      updatedAtMs: Math.max(prev.updatedAtMs, safeMs),
    };
  } else {
    const created: ListeningBucket = {
      dateKey,
      monthKey,
      trackId,
      trackTitle: payload.title.trim(),
      trackAuthor: payload.author.trim(),
      effectId,
      effectLabel,
      listenedSeconds: secs,
      playCount: payload.incrementPlayCount ? 1 : 0,
      updatedAtMs: safeMs,
    };
    buckets.push(created);
  }

  const startedAtMs =
    current.startedAtMs > 0 ? Math.min(current.startedAtMs, safeMs) : safeMs;
  const next: MonthlyHistorySnapshot = {
    version: 1,
    startedAtMs,
    buckets,
  };
  if (typeof localStorage !== 'undefined') {
    try {
      localStorage.setItem(MONTHLY_FALLBACK_STORAGE_KEY, JSON.stringify(next));
    } catch {
      // Ignora erro de quota
    }
  }
  return next;
}

export function clearMonthlyHistoryFallback(): void {
  if (typeof localStorage === 'undefined') return;
  try {
    localStorage.removeItem(MONTHLY_FALLBACK_STORAGE_KEY);
  } catch {
    // Ignora
  }
}

export function truncateCanvasText(
  ctx: CanvasRenderingContext2D,
  text: string,
  maxWidth: number,
): string {
  const clean = text.trim();
  if (!clean) return '';
  if (maxWidth <= 0) return '…';
  if (ctx.measureText(clean).width <= maxWidth) return clean;

  const ellipsis = '…';
  let lo = 0;
  let hi = clean.length;
  while (lo < hi) {
    const mid = Math.ceil((lo + hi) / 2);
    const candidate = `${clean.slice(0, mid).trimEnd()}${ellipsis}`;
    if (ctx.measureText(candidate).width <= maxWidth) {
      lo = mid;
    } else {
      hi = mid - 1;
    }
  }
  if (lo <= 0) return ellipsis;
  return `${clean.slice(0, lo).trimEnd()}${ellipsis}`;
}

function drawRoundedRect(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  w: number,
  h: number,
  radius: number,
): void {
  ctx.beginPath();
  if (typeof ctx.roundRect === 'function') {
    ctx.roundRect(x, y, w, h, radius);
  } else {
    const r = Math.min(radius, w / 2, h / 2);
    ctx.moveTo(x + r, y);
    ctx.lineTo(x + w - r, y);
    ctx.quadraticCurveTo(x + w, y, x + w, y + r);
    ctx.lineTo(x + w, y + h - r);
    ctx.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
    ctx.lineTo(x + r, y + h);
    ctx.quadraticCurveTo(x, y + h, x, y + h - r);
    ctx.lineTo(x, y + r);
    ctx.quadraticCurveTo(x, y, x + r, y);
  }
  ctx.closePath();
}

export function renderMonthlyRecapCanvas(
  canvas: HTMLCanvasElement,
  summary: MonthlyRecapSummary,
): boolean {
  canvas.width = RECAP_CANVAS_WIDTH;
  canvas.height = RECAP_CANVAS_HEIGHT;
  const ctx = canvas.getContext('2d');
  if (!ctx) return false;

  const W = RECAP_CANVAS_WIDTH;
  const H = RECAP_CANVAS_HEIGHT;
  const pad = 64;

  // Fundo Dark Studio com brilho sutil violeta/ciano (100% vetorial no aparelho)
  const bgGrad = ctx.createLinearGradient(0, 0, W, H);
  bgGrad.addColorStop(0, '#0E1016');
  bgGrad.addColorStop(0.55, '#131624');
  bgGrad.addColorStop(1, '#0B0D14');
  ctx.fillStyle = bgGrad;
  ctx.fillRect(0, 0, W, H);

  const glowTop = ctx.createRadialGradient(W * 0.85, 110, 20, W * 0.85, 110, 420);
  glowTop.addColorStop(0, 'rgba(139, 92, 246, 0.28)');
  glowTop.addColorStop(1, 'rgba(139, 92, 246, 0)');
  ctx.fillStyle = glowTop;
  ctx.fillRect(0, 0, W, H);

  const glowBottom = ctx.createRadialGradient(W * 0.15, H - 140, 20, W * 0.15, H - 140, 380);
  glowBottom.addColorStop(0, 'rgba(6, 182, 212, 0.20)');
  glowBottom.addColorStop(1, 'rgba(6, 182, 212, 0)');
  ctx.fillStyle = glowBottom;
  ctx.fillRect(0, 0, W, H);

  // Cabeçalho
  ctx.fillStyle = '#A78BFA';
  ctx.font = '700 24px system-ui, -apple-system, sans-serif';
  ctx.fillText('SLOWCORE STUDIO · RETROSPECTIVA', pad, 96);

  ctx.fillStyle = '#F9FAFB';
  ctx.font = '800 54px system-ui, -apple-system, sans-serif';
  ctx.fillText(truncateCanvasText(ctx, summary.monthLabel, W - pad * 2), pad, 162);

  if (summary.trackingStartedLabelPtBr) {
    ctx.fillStyle = '#9CA3AF';
    ctx.font = '500 22px system-ui, -apple-system, sans-serif';
    ctx.fillText(`Contando neste aparelho desde ${summary.trackingStartedLabelPtBr}`, pad, 204);
  }

  // Grade 2x2 de métricas principais
  const cardGap = 24;
  const cardW = (W - pad * 2 - cardGap) / 2;
  const cardH = 156;
  const gridTop = 246;

  const cards = [
    {
      label: 'TEMPO OUVIDO',
      value: formatDurationPtBr(summary.totalListenedSeconds),
      accent: '#C4B5FD',
      sub: `${summary.uniqueDaysCount} dia(s) ativos`,
    },
    {
      label: 'MÚSICAS E ARTISTAS',
      value: `${summary.uniqueTracksCount} faixa(s)`,
      accent: '#67E8F9',
      sub: `${summary.uniqueArtistsCount} artista(s) · ${summary.totalPlays}x completas`,
    },
    {
      label: 'EFEITO FAVORITO',
      value: summary.favoriteEffect?.effectLabel ?? 'Nenhum ainda',
      accent: '#F9A8D4',
      sub: summary.favoriteEffect
        ? `${summary.favoriteEffect.sharePercent}% do tempo (${formatDurationPtBr(summary.favoriteEffect.listenedSeconds)})`
        : 'Toque músicas com efeitos no mês',
    },
    {
      label: 'DIA EM QUE MAIS OUVIU',
      value: summary.peakDay?.labelPtBr ?? '—',
      accent: '#A7F3D0',
      sub: summary.peakDay ? formatDurationPtBr(summary.peakDay.listenedSeconds) : 'Sem registros ainda',
    },
  ];

  cards.forEach((card, index) => {
    const col = index % 2;
    const row = Math.floor(index / 2);
    const x = pad + col * (cardW + cardGap);
    const y = gridTop + row * (cardH + cardGap);

    drawRoundedRect(ctx, x, y, cardW, cardH, 24);
    ctx.fillStyle = '#161A24';
    ctx.fill();
    ctx.lineWidth = 2;
    ctx.strokeStyle = '#262B3A';
    ctx.stroke();

    ctx.fillStyle = '#9CA3AF';
    ctx.font = '700 18px system-ui, -apple-system, sans-serif';
    ctx.fillText(card.label, x + 28, y + 42);

    ctx.fillStyle = card.accent;
    ctx.font = '800 34px system-ui, -apple-system, sans-serif';
    ctx.fillText(truncateCanvasText(ctx, card.value, cardW - 56), x + 28, y + 92);

    ctx.fillStyle = '#D1D5DB';
    ctx.font = '500 20px system-ui, -apple-system, sans-serif';
    ctx.fillText(truncateCanvasText(ctx, card.sub, cardW - 56), x + 28, y + 128);
  });

  // Seções inferiores: Top Músicas & Top Artistas
  const listTop = gridTop + cardH * 2 + cardGap + 42;
  const drawListSection = (
    yStart: number,
    sectionTitle: string,
    items: readonly { readonly primary: string; readonly secondary: string }[],
    emptyLabel: string,
  ): number => {
    drawRoundedRect(ctx, pad, yStart, W - pad * 2, 286, 24);
    ctx.fillStyle = '#161A24';
    ctx.fill();
    ctx.lineWidth = 2;
    ctx.strokeStyle = '#262B3A';
    ctx.stroke();

    ctx.fillStyle = '#A78BFA';
    ctx.font = '700 20px system-ui, -apple-system, sans-serif';
    ctx.fillText(sectionTitle, pad + 32, yStart + 46);

    if (items.length === 0) {
      ctx.fillStyle = '#9CA3AF';
      ctx.font = '500 24px system-ui, -apple-system, sans-serif';
      ctx.fillText(emptyLabel, pad + 32, yStart + 120);
      return yStart + 286;
    }

    items.slice(0, 3).forEach((item, idx) => {
      const rowY = yStart + 98 + idx * 66;
      ctx.fillStyle = '#8B5CF6';
      ctx.font = '800 26px system-ui, -apple-system, sans-serif';
      ctx.fillText(`${idx + 1}.`, pad + 32, rowY);

      ctx.fillStyle = '#F3F4F6';
      ctx.font = '700 26px system-ui, -apple-system, sans-serif';
      ctx.fillText(truncateCanvasText(ctx, item.primary, W - pad * 2 - 280), pad + 78, rowY);

      ctx.fillStyle = '#67E8F9';
      ctx.font = '600 22px system-ui, -apple-system, sans-serif';
      const secWidth = ctx.measureText(item.secondary).width;
      ctx.fillText(item.secondary, W - pad - 32 - secWidth, rowY);
    });

    return yStart + 286;
  };

  const afterTracks = drawListSection(
    listTop,
    'TOP MÚSICAS DO MÊS',
    summary.topTracks.map((t) => ({
      primary: t.title,
      secondary: formatDurationPtBr(t.listenedSeconds),
    })),
    'Nenhuma música registrada neste mês.',
  );

  drawListSection(
    afterTracks + 24,
    'TOP ARTISTAS DO MÊS',
    summary.topArtists.map((a) => ({
      primary: a.artistName,
      secondary: formatDurationPtBr(a.listenedSeconds),
    })),
    'Nenhum artista registrado neste mês.',
  );

  // Rodapé 100% local
  ctx.fillStyle = '#6B7280';
  ctx.font = '600 20px system-ui, -apple-system, sans-serif';
  ctx.fillText('SlowCore Studio · 100% no seu aparelho · Nada é enviado', pad, H - 46);

  return true;
}

export function buildRecapPngFileName(monthKey: string): string {
  const cleanMonth = MONTH_KEY_REGEX.test(monthKey) ? monthKey : 'mes';
  return `slowcore-retrospectiva-${cleanMonth}.png`;
}

export function exportMonthlyRecapPngBase64(
  summary: MonthlyRecapSummary,
  createCanvas: () => HTMLCanvasElement | null = () =>
    typeof document !== 'undefined' ? document.createElement('canvas') : null,
): CanvasRenderResult {
  const fileName = buildRecapPngFileName(summary.monthKey);
  const canvas = createCanvas();
  if (!canvas) {
    return {
      ok: false,
      fileName,
      error: 'Ambiente atual não suporta criação da imagem.',
    };
  }
  const rendered = renderMonthlyRecapCanvas(canvas, summary);
  if (!rendered) {
    return {
      ok: false,
      fileName,
      error: 'Não foi possível desenhar a retrospectiva no aparelho.',
    };
  }
  const dataUrl = typeof canvas.toDataURL === 'function' ? canvas.toDataURL('image/png') : '';
  if (!dataUrl || !dataUrl.startsWith('data:image/png;base64,')) {
    return {
      ok: false,
      fileName,
      error: 'Falha ao gerar o arquivo PNG da retrospectiva.',
    };
  }
  return {
    ok: true,
    base64: dataUrl,
    fileName,
  };
}
