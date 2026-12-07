import type { SupportedPlatform } from '../shared/messages.js';

export interface YouTubeSessionSnapshot {
  readonly platform: SupportedPlatform | null;
  readonly videoId: string | null;
  readonly videoKey: string | null;
  readonly trackTitle: string | null;
  readonly videoElement: HTMLVideoElement | null;
  readonly adPlaying: boolean;
}

export interface YouTubeSessionObserverOptions {
  readonly doc?: Document;
  readonly win?: Window;
  readonly onStateChange: (snapshot: YouTubeSessionSnapshot) => void;
}

export function detectSupportedPlatform(urlString: string): SupportedPlatform | null {
  try {
    const parsed = new URL(urlString);
    if (parsed.hostname === 'music.youtube.com') {
      return 'youtube-music';
    }
    if (parsed.hostname === 'm.youtube.com') {
      return 'youtube-mobile';
    }
    if (parsed.hostname === 'www.youtube.com' || parsed.hostname === 'youtube.com') {
      return 'youtube';
    }
    return null;
  } catch {
    return null;
  }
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

export function buildVideoKey(videoId: string | null): string | null {
  if (!videoId || videoId.trim().length === 0) {
    return null;
  }
  return `youtube:${videoId.trim()}`;
}

export function cleanTrackTitle(rawTitle: string): string | null {
  const cleaned = rawTitle
    .replace(/\s*-\s*YouTube Music\s*$/i, '')
    .replace(/\s*-\s*YouTube\s*$/i, '')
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

export function findPrimaryVideoElement(doc: Document): HTMLVideoElement | null {
  return (
    doc.querySelector<HTMLVideoElement>('#movie_player video.html5-main-video') ??
    doc.querySelector<HTMLVideoElement>('ytm-player video.html5-main-video') ??
    doc.querySelector<HTMLVideoElement>('video.html5-main-video') ??
    doc.querySelector<HTMLVideoElement>('video.video-stream') ??
    doc.querySelector<HTMLVideoElement>('video')
  );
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
    }

    if (typeof MutationObserver === 'function' && this.doc.documentElement) {
      this.mutationObserver = new MutationObserver(() => {
        this.scheduleRefresh();
      });
      this.mutationObserver.observe(this.doc.documentElement, {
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
    const platform = detectSupportedPlatform(href);
    const fallbackHref =
      platform === 'youtube-music' ? findFallbackTrackHref(this.doc) : null;
    const videoId = extractYouTubeVideoId(href, fallbackHref);
    const videoKey = buildVideoKey(videoId);
    const rawTitle = cleanTrackTitle(this.doc.title ?? '');
    const trackTitle =
      rawTitle ??
      (platform === 'youtube-mobile' ? findMobileTrackTitle(this.doc) : null);
    const videoElement = findPrimaryVideoElement(this.doc);
    const adPlaying = isYouTubeAdPlaying(this.doc);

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
