import type { SupportedPlatform } from '../shared/messages.js';
import {
  detectDrmRestrictedSite,
  detectSupportedPlatform,
} from '../shared/siteSupport.js';

export { detectSupportedPlatform };

export interface YouTubeSessionSnapshot {
  readonly platform: SupportedPlatform | null;
  readonly videoId: string | null;
  readonly videoKey: string | null;
  readonly trackTitle: string | null;
  readonly videoElement: HTMLMediaElement | null;
  readonly adPlaying: boolean;
}

export interface YouTubeSessionObserverOptions {
  readonly doc?: Document;
  readonly win?: Window;
  readonly onStateChange: (snapshot: YouTubeSessionSnapshot) => void;
  /** Player que o site toca sem colocar na página (SoundCloud no APK). */
  readonly getDetachedMedia?: () => HTMLMediaElement | null;
  /** A página mudou (ex.: o site refez o conteúdo e apagou o botão do SlowCore). */
  readonly onPageMutation?: () => void;
}

function extractVideoIdFromUrl(rawUrl: string): string | null {
  try {
    const parsed = new URL(rawUrl, 'https://www.youtube.com');
    const queryV = parsed.searchParams.get('v');
    if (queryV && queryV.trim().length > 0) {
      return queryV.trim();
    }

    const match = /^\/(?:shorts|live|embed)\/([^/?#]+)/.exec(parsed.pathname);
    if (match && match[1]) {
      return match[1];
    }

    return null;
  } catch {
    return null;
  }
}

export function extractYouTubeVideoId(
  urlString: string,
  fallbackHref?: string | null,
): string | null {
  const direct = extractVideoIdFromUrl(urlString);
  if (direct) {
    return direct;
  }

  if (fallbackHref && fallbackHref.trim().length > 0) {
    return extractVideoIdFromUrl(fallbackHref);
  }

  return null;
}

export function buildVideoKey(
  videoId: string | null,
  platform: SupportedPlatform | null = 'youtube',
): string | null {
  if (!videoId || videoId.trim().length === 0) {
    return null;
  }
  const prefix =
    platform === 'soundcloud'
      ? 'soundcloud'
      : platform === 'bandcamp'
        ? 'bandcamp'
        : platform === 'html5'
          ? 'html5'
          : 'youtube';
  return `${prefix}:${videoId.trim()}`;
}

export function cleanTrackTitle(rawTitle: string): string | null {
  const cleaned = rawTitle
    .replace(/\s*-\s*YouTube Music\s*$/i, '')
    .replace(/\s*-\s*YouTube\s*$/i, '')
    .replace(/\s*\|\s*Listen online for free on SoundCloud\s*$/i, '')
    .replace(/\s*\|\s*SoundCloud\s*$/i, '')
    .replace(/^Stream\s+(.+?)\s+on SoundCloud$/i, '$1')
    .replace(/\s*\|\s*Bandcamp\s*$/i, '')
    .trim();

  return cleaned.length > 0 ? cleaned : null;
}

export function isYouTubeAdPlaying(doc: Document): boolean {
  return Boolean(
    doc.querySelector(
      '.html5-video-player.ad-showing, .html5-video-player.ad-interrupting, .ad-showing video, .ytp-ad-player-overlay, .ytp-ad-player-overlay-layout',
    ),
  );
}

export function findPrimaryVideoElement(doc: Document): HTMLMediaElement | null {
  return (
    doc.querySelector<HTMLVideoElement>('#movie_player video.html5-main-video') ??
    doc.querySelector<HTMLVideoElement>('ytm-player video.html5-main-video') ??
    doc.querySelector<HTMLVideoElement>('video.html5-main-video') ??
    doc.querySelector<HTMLVideoElement>('video.video-stream') ??
    doc.querySelector<HTMLVideoElement>('video')
  );
}

export function findPrimaryMediaElement(
  doc: Document,
  platform?: SupportedPlatform | null,
  detachedMedia: HTMLMediaElement | null = null,
): HTMLMediaElement | null {
  if (
    platform === 'youtube' ||
    platform === 'youtube-mobile' ||
    platform === 'youtube-music'
  ) {
    return findPrimaryVideoElement(doc) ?? doc.querySelector<HTMLAudioElement>('audio');
  }

  if (typeof doc.querySelectorAll === 'function') {
    const candidates = Array.from(
      doc.querySelectorAll<HTMLMediaElement>('audio, video'),
    );
    // Etapa 10.9: o SoundCloud toca por um <audio> que nunca entra na página
    if (detachedMedia && !candidates.includes(detachedMedia)) {
      candidates.unshift(detachedMedia);
    }
    if (candidates.length > 0) {
      const playing = candidates.find((el) => !el.paused && !el.ended);
      if (playing) {
        return playing;
      }
      // pausado: fica no que já carregou (no Bandcamp há um <video> vazio antes do <audio>)
      const ready =
        candidates.find((el) => (el.readyState ?? 0) > 0) ??
        candidates.find((el) => Boolean(el.currentSrc || el.src));
      return ready ?? candidates[0] ?? null;
    }
  }

  return doc.querySelector<HTMLMediaElement>('audio') ?? findPrimaryVideoElement(doc);
}

function findSoundCloudTrackTitle(doc: Document): string | null {
  const el =
    doc.querySelector<HTMLElement>(
      '.playbackSoundTitle__title span:last-child, .playbackSoundTitle__title, h1.soundTitle__title span',
    ) ??
    // site de celular: primeiro o player do rodapé (a faixa que toca), depois a página aberta
    doc.querySelector<HTMLElement>('[class*="MiniPlayer_MiniPlayerTrack"]') ??
    doc.querySelector<HTMLElement>('h1[class*="PlayableHeader_Title"]');
  const raw = el?.textContent?.trim() ?? '';
  return raw.length > 0 ? cleanTrackTitle(raw) : null;
}

function findBandcampTrackTitle(doc: Document): string | null {
  const el = doc.querySelector<HTMLElement>(
    '.trackTitle, h2.trackTitle, .track_info .title',
  );
  const raw = el?.textContent?.trim() ?? '';
  return raw.length > 0 ? cleanTrackTitle(raw) : null;
}

function extractGenericMediaTrackId(urlString: string): string | null {
  try {
    const parsed = new URL(urlString);
    if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
      return null;
    }
    const path = parsed.pathname.replace(/\/+$/, '') || '/';
    return `${parsed.hostname.toLowerCase()}${path}`;
  } catch {
    return null;
  }
}

function findMobileTrackTitle(doc: Document): string | null {
  const el = doc.querySelector<HTMLElement>(
    '.slim-video-information-title, ytm-slim-video-metadata-section-renderer h2',
  );
  const raw = el?.textContent?.trim() ?? '';
  return raw.length > 0 ? cleanTrackTitle(raw) : null;
}

function findFallbackTrackHref(doc: Document): string | null {
  const anchor = doc.querySelector<HTMLAnchorElement>(
    'ytmusic-player-bar a.yt-simple-endpoint[href*="v="]',
  );
  return anchor?.getAttribute('href') ?? null;
}

function snapshotEquals(
  a: YouTubeSessionSnapshot | null,
  b: YouTubeSessionSnapshot,
): boolean {
  if (!a) return false;
  return (
    a.platform === b.platform &&
    a.videoId === b.videoId &&
    a.videoKey === b.videoKey &&
    a.trackTitle === b.trackTitle &&
    a.videoElement === b.videoElement &&
    a.adPlaying === b.adPlaying
  );
}

export class YouTubeSessionObserver {
  private readonly doc: Document;
  private readonly win: Window;
  private readonly onStateChange: (snapshot: YouTubeSessionSnapshot) => void;
  private readonly getDetachedMedia: () => HTMLMediaElement | null;
  private readonly onPageMutation: () => void;

  private mutationObserver: MutationObserver | null = null;
  private lastSnapshot: YouTubeSessionSnapshot | null = null;
  private refreshScheduled = false;
  private started = false;

  private readonly handleNavigation = () => {
    this.scheduleRefresh();
  };

  constructor(options: YouTubeSessionObserverOptions) {
    this.doc = options.doc ?? document;
    this.win = options.win ?? window;
    this.onStateChange = options.onStateChange;
    this.getDetachedMedia = options.getDetachedMedia ?? (() => null);
    this.onPageMutation = options.onPageMutation ?? (() => undefined);
  }

  start(): void {
    if (this.started) {
      return;
    }
    this.started = true;

    this.win.addEventListener('yt-navigate-finish', this.handleNavigation);
    this.win.addEventListener('state-navigateend', this.handleNavigation);
    this.win.addEventListener('popstate', this.handleNavigation);
    if (typeof this.doc.addEventListener === 'function') {
      this.doc.addEventListener('fullscreenchange', this.handleNavigation);
      this.doc.addEventListener('play', this.handleNavigation, true);
      this.doc.addEventListener('loadedmetadata', this.handleNavigation, true);
    }

    if (typeof MutationObserver === 'function' && this.doc.documentElement) {
      this.mutationObserver = new MutationObserver(() => {
        this.onPageMutation();
        this.scheduleRefresh();
      });
      // no documento, e não no <html>: o SoundCloud troca o <html> inteiro ao iniciar
      this.mutationObserver.observe(this.doc, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ['class', 'src'],
      });
    }

    this.refresh();
  }

  refresh(): YouTubeSessionSnapshot {
    const href = this.win.location?.href ?? '';
    let platform = detectSupportedPlatform(href);
    const isYouTube =
      platform === 'youtube' ||
      platform === 'youtube-mobile' ||
      platform === 'youtube-music';

    let videoElement = findPrimaryMediaElement(
      this.doc,
      platform,
      this.getDetachedMedia(),
    );
    if (platform === null && detectDrmRestrictedSite(href) === null) {
      const html5Media = findPrimaryMediaElement(this.doc, 'html5');
      if (html5Media !== null && /^https?:/i.test(href)) {
        platform = 'html5';
        videoElement = html5Media;
      }
    }

    const fallbackHref =
      platform === 'youtube-music' ? findFallbackTrackHref(this.doc) : null;
    const videoId = isYouTube
      ? extractYouTubeVideoId(href, fallbackHref)
      : platform !== null
        ? extractGenericMediaTrackId(href)
        : null;
    const videoKey = buildVideoKey(videoId, platform);

    const domTitle =
      platform === 'soundcloud'
        ? findSoundCloudTrackTitle(this.doc)
        : platform === 'bandcamp'
          ? findBandcampTrackTitle(this.doc)
          : platform === 'youtube-mobile'
            ? findMobileTrackTitle(this.doc)
            : null;
    const rawTitle = cleanTrackTitle(this.doc.title ?? '');
    const trackTitle = domTitle ?? rawTitle;
    const adPlaying = isYouTube ? isYouTubeAdPlaying(this.doc) : false;

    const nextSnapshot: YouTubeSessionSnapshot = {
      platform,
      videoId,
      videoKey,
      trackTitle,
      videoElement,
      adPlaying,
    };

    if (!snapshotEquals(this.lastSnapshot, nextSnapshot)) {
      this.lastSnapshot = nextSnapshot;
      this.onStateChange(nextSnapshot);
    }

    return nextSnapshot;
  }

  stop(): void {
    if (!this.started) {
      return;
    }
    this.started = false;
    this.win.removeEventListener('yt-navigate-finish', this.handleNavigation);
    this.win.removeEventListener('state-navigateend', this.handleNavigation);
    this.win.removeEventListener('popstate', this.handleNavigation);
    if (typeof this.doc.removeEventListener === 'function') {
      this.doc.removeEventListener('fullscreenchange', this.handleNavigation);
      this.doc.removeEventListener('play', this.handleNavigation, true);
      this.doc.removeEventListener('loadedmetadata', this.handleNavigation, true);
    }

    if (this.mutationObserver) {
      this.mutationObserver.disconnect();
      this.mutationObserver = null;
    }
  }

  private scheduleRefresh(): void {
    if (this.refreshScheduled || !this.started) {
      return;
    }
    this.refreshScheduled = true;
    queueMicrotask(() => {
      this.refreshScheduled = false;
      if (this.started) {
        this.refresh();
      }
    });
  }
}
