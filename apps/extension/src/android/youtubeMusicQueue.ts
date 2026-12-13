/**
 * Leitura local da fila de rádio aberta no YouTube Music (Etapa 13.4 — Plano B).
 *
 * Não faz chamadas de rede nem contorna bloqueios: apenas lê os títulos já
 * renderizados na fila do player do YouTube Music para salvar offline no aparelho.
 */

import type { SaveRadioQueuePayload, SaveRadioQueueTrackInput } from './androidBridge.js';

export const MAX_SAVED_RADIO_ITEMS = 50;

const VIDEO_ID_REGEX = /^[A-Za-z0-9_-]{11}$/;
const YOUTUBE_SUFFIX_RE = /\s*(?:-\s*Topic|VEVO|Oficial|Official(?:\s+Channel)?)\s*$/i;

export function cleanArtistDisplayName(raw: string): string {
  const firstSegment = raw
    .split(/[•·]/)
    .map((part) => part.trim())
    .find(Boolean) ?? '';
  const cleaned = firstSegment.replace(YOUTUBE_SUFFIX_RE, '').trim();
  return cleaned || firstSegment;
}

function extractVideoIdFromUrl(rawUrl: string): string {
  if (!rawUrl) return '';
  try {
    const parsed = new URL(rawUrl, 'https://music.youtube.com');
    const v = parsed.searchParams.get('v')?.trim() ?? '';
    return VIDEO_ID_REGEX.test(v) ? v : '';
  } catch {
    return '';
  }
}

function firstText(root: Element, selectors: readonly string[]): string {
  for (const selector of selectors) {
    const el = root.querySelector(selector);
    const text = el?.textContent?.trim() ?? '';
    if (text) return text;
  }
  return '';
}

function collectQueueNodes(doc: Document): Element[] {
  const direct = Array.from(doc.querySelectorAll('ytmusic-player-queue-item'));
  if (direct.length > 0) return direct;
  return Array.from(
    doc.querySelectorAll('ytmusic-player-queue ytmusic-responsive-list-item-renderer'),
  );
}

export function readYouTubeMusicQueue(
  doc: Document,
  win?: { readonly location?: { readonly href?: string; readonly hostname?: string } },
): SaveRadioQueuePayload | null {
  const hostname = win?.location?.hostname?.toLowerCase() ?? 'music.youtube.com';
  if (hostname !== 'music.youtube.com') {
    return null;
  }

  const rows = collectQueueNodes(doc);
  if (rows.length === 0) {
    return null;
  }

  const pageHref = win?.location?.href ?? '';
  const currentPageVideoId = extractVideoIdFromUrl(pageHref);

  const tracks: SaveRadioQueueTrackInput[] = [];
  const seenKeys = new Set<string>();
  let selectedTitle = '';

  for (const row of rows) {
    const title = firstText(row, [
      '.song-title',
      'yt-formatted-string.title',
      '.title',
      'a[href*="watch?v="]',
    ]);
    if (!title) continue;

    const rawArtist = firstText(row, [
      '.byline',
      '.secondary-flex-columns yt-formatted-string',
      '.secondary-flex-columns',
      '.subtitle',
    ]);
    const artist = cleanArtistDisplayName(rawArtist);

    const anchorHref =
      row.querySelector<HTMLAnchorElement>('a[href*="watch?v="]')?.getAttribute('href') ?? '';
    const isSelected = row.hasAttribute('selected') || row.getAttribute('selected') === 'true';
    let videoId = extractVideoIdFromUrl(anchorHref);
    if (!videoId && isSelected && currentPageVideoId) {
      videoId = currentPageVideoId;
    }

    const dedupeKey = videoId
      ? `vid:${videoId}`
      : `txt:${title.toLowerCase()}|${artist.toLowerCase()}`;
    if (seenKeys.has(dedupeKey)) continue;
    seenKeys.add(dedupeKey);

    const rawThumb =
      row.querySelector<HTMLImageElement>('img#img, img')?.getAttribute('src')?.trim() ?? '';
    const thumbnailUrl =
      rawThumb.startsWith('https://') || rawThumb.startsWith('http://')
        ? rawThumb
        : videoId
          ? `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`
          : '';

    if (isSelected && !selectedTitle) {
      selectedTitle = title;
    }

    tracks.push({
      title,
      artist,
      ...(videoId ? { videoId } : {}),
      ...(thumbnailUrl ? { thumbnailUrl } : {}),
    });

    if (tracks.length >= MAX_SAVED_RADIO_ITEMS) break;
  }

  if (tracks.length === 0) {
    return null;
  }

  const leadTitle = selectedTitle || tracks[0]!.title;
  const name = leadTitle ? `Rádio · ${leadTitle}`.slice(0, 80) : 'Rádio do YouTube Music';

  return {
    name,
    sourceUrl: pageHref,
    tracks,
  };
}
