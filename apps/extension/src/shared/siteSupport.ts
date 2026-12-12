import type { SupportedPlatform } from './messages.js';

export interface DrmRestrictedInfo {
  readonly domain: string;
  readonly serviceName: string;
  readonly reason: string;
}

export interface SitePermissionRequest {
  readonly label: string;
  readonly origins: readonly string[];
  readonly platformHint: 'soundcloud' | 'bandcamp' | 'html5';
}

export const BUILTIN_YOUTUBE_HOSTNAMES = new Set([
  'www.youtube.com',
  'youtube.com',
  'm.youtube.com',
  'music.youtube.com',
]);

export const BUILTIN_YOUTUBE_ORIGIN_PATTERNS = new Set([
  'https://www.youtube.com/*',
  'https://youtube.com/*',
  'https://m.youtube.com/*',
  'https://music.youtube.com/*',
]);

/** Etapa 10.9: aviso do popup e da gaveta em sites que não liberam o som (ex.: Bandcamp). */
export const LIMITED_EFFECTS_NOTICE =
  'Este site só libera velocidade e tom. Eco, graves e ambientes não funcionam aqui.';

export const SOUNDCLOUD_ORIGINS: readonly string[] = [
  'https://soundcloud.com/*',
  'https://*.soundcloud.com/*',
];

export const BANDCAMP_ORIGINS: readonly string[] = [
  'https://bandcamp.com/*',
  'https://*.bandcamp.com/*',
];

export const DRM_RESTRICTED_DOMAINS: readonly DrmRestrictedInfo[] = [
  {
    domain: 'spotify.com',
    serviceName: 'Spotify Web',
    reason:
      'O Spotify Web protege o áudio com DRM (Widevine/EME), bloqueando leitura pela Web Audio API no navegador.',
  },
  {
    domain: 'music.apple.com',
    serviceName: 'Apple Music',
    reason:
      'O Apple Music usa reprodução protegida por DRM no navegador, impedindo alterações de áudio pela extensão.',
  },
  {
    domain: 'tidal.com',
    serviceName: 'TIDAL',
    reason:
      'O TIDAL protege faixas com DRM no navegador e não permite acesso seguro pela Web Audio API.',
  },
  {
    domain: 'deezer.com',
    serviceName: 'Deezer',
    reason:
      'O Deezer transmite faixas protegidas por DRM (EME) no player web.',
  },
  {
    domain: 'music.amazon.',
    serviceName: 'Amazon Music',
    reason:
      'O Amazon Music utiliza DRM no navegador, impedindo captura ou processamento ao vivo sem violação.',
  },
  {
    domain: 'netflix.com',
    serviceName: 'Netflix',
    reason: 'Streaming protegido por DRM (Widevine/PlayReady).',
  },
  {
    domain: 'primevideo.com',
    serviceName: 'Prime Video',
    reason: 'Streaming protegido por DRM.',
  },
  {
    domain: 'disneyplus.com',
    serviceName: 'Disney+',
    reason: 'Streaming protegido por DRM.',
  },
];

function parseHttpUrl(rawUrl: string): URL | null {
  try {
    const parsed = new URL(rawUrl);
    if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

function matchesDomainOrSubdomain(hostname: string, domain: string): boolean {
  if (domain.endsWith('.')) {
    return hostname.startsWith(domain) || hostname.includes(`.${domain}`);
  }
  return hostname === domain || hostname.endsWith(`.${domain}`);
}

export function detectBuiltInPlatform(
  urlString: string,
): 'youtube' | 'youtube-mobile' | 'youtube-music' | null {
  const parsed = parseHttpUrl(urlString);
  if (!parsed) {
    return null;
  }
  const host = parsed.hostname.toLowerCase();
  if (host === 'music.youtube.com') {
    return 'youtube-music';
  }
  if (host === 'm.youtube.com') {
    return 'youtube-mobile';
  }
  if (host === 'www.youtube.com' || host === 'youtube.com') {
    return 'youtube';
  }
  return null;
}

export function detectDrmRestrictedSite(urlString: string): DrmRestrictedInfo | null {
  const parsed = parseHttpUrl(urlString);
  if (!parsed) {
    return null;
  }
  const host = parsed.hostname.toLowerCase();
  for (const entry of DRM_RESTRICTED_DOMAINS) {
    if (matchesDomainOrSubdomain(host, entry.domain)) {
      return entry;
    }
  }
  return null;
}

export function detectSupportedPlatform(urlString: string): SupportedPlatform | null {
  const builtin = detectBuiltInPlatform(urlString);
  if (builtin !== null) {
    return builtin;
  }
  if (detectDrmRestrictedSite(urlString) !== null) {
    return null;
  }
  const parsed = parseHttpUrl(urlString);
  if (!parsed) {
    return null;
  }
  const host = parsed.hostname.toLowerCase();
  if (matchesDomainOrSubdomain(host, 'soundcloud.com')) {
    return 'soundcloud';
  }
  if (matchesDomainOrSubdomain(host, 'bandcamp.com')) {
    return 'bandcamp';
  }
  return null;
}

export function getSitePermissionRequest(urlString: string): SitePermissionRequest | null {
  if (detectBuiltInPlatform(urlString) !== null) {
    return null;
  }
  if (detectDrmRestrictedSite(urlString) !== null) {
    return null;
  }
  const parsed = parseHttpUrl(urlString);
  if (!parsed) {
    return null;
  }
  const host = parsed.hostname.toLowerCase();
  if (matchesDomainOrSubdomain(host, 'soundcloud.com')) {
    return {
      label: 'SoundCloud',
      origins: SOUNDCLOUD_ORIGINS,
      platformHint: 'soundcloud',
    };
  }
  if (matchesDomainOrSubdomain(host, 'bandcamp.com')) {
    return {
      label: 'Bandcamp',
      origins: BANDCAMP_ORIGINS,
      platformHint: 'bandcamp',
    };
  }
  return {
    label: host,
    origins: [`${parsed.origin}/*`],
    platformHint: 'html5',
  };
}

export function formatPlatformDisplayName(platform: SupportedPlatform | null): string {
  switch (platform) {
    case 'youtube-music':
      return 'YouTube Music';
    case 'youtube-mobile':
      return 'YouTube Mobile';
    case 'youtube':
      return 'YouTube';
    case 'soundcloud':
      return 'SoundCloud';
    case 'bandcamp':
      return 'Bandcamp';
    case 'html5':
      return 'Player HTML5';
    case 'tab-capture':
      return 'Modo Compatibilidade';
    default:
      return 'Site não suportado';
  }
}

const RESTRICTED_TAB_CAPTURE_HOSTNAMES = [
  'chrome.google.com',
  'chromewebstore.google.com',
  'microsoftedge.microsoft.com',
  'addons.mozilla.org',
] as const;

export function canUseTabCaptureOnUrl(urlString: string | undefined): boolean {
  if (!urlString) {
    return false;
  }
  const parsed = parseHttpUrl(urlString);
  if (!parsed) {
    return false;
  }
  const host = parsed.hostname.toLowerCase();
  return !RESTRICTED_TAB_CAPTURE_HOSTNAMES.some((blocked) =>
    matchesDomainOrSubdomain(host, blocked),
  );
}

export function formatTabCaptureServiceLabel(
  urlString: string | undefined,
): string | null {
  if (!urlString) {
    return null;
  }
  const drmInfo = detectDrmRestrictedSite(urlString);
  if (drmInfo) {
    return drmInfo.serviceName;
  }
  const parsed = parseHttpUrl(urlString);
  if (!parsed) {
    return null;
  }
  return parsed.hostname.toLowerCase().replace(/^www\./, '');
}

export function filterOptionalGrantedOrigins(
  origins: readonly string[] | undefined,
): string[] {
  if (!origins || origins.length === 0) {
    return [];
  }
  const unique = new Set<string>();
  for (const item of origins) {
    const trimmed = item.trim();
    if (!trimmed || BUILTIN_YOUTUBE_ORIGIN_PATTERNS.has(trimmed)) {
      continue;
    }
    unique.add(trimmed);
  }
  return Array.from(unique);
}
