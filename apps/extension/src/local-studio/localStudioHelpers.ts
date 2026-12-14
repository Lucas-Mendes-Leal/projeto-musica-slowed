import type { AmbiencePresetId, PresetId } from '@slowcore/audio-presets';
import type { PersonalPlaylistTrack } from '../android/androidBridge.js';
import { resolveTrackThumbnailUrl } from '../shared/textFormat';
import {
  DEFAULT_CROSSFADE_CONFIG,
  sanitizeCrossfadeConfig,
  type CrossfadeConfig,
  type LocalStudioAudioAdapter,
} from './localPlayer';
import type { EmbeddedLyricsData } from './lyrics';
import { createLazyQueueItem, type QueueItem } from './playlistQueue';
import type { CachedTrackAnalysis } from './trackAnalysisCache';

/** Como nos players de música: passou disso, "anterior" recomeça a faixa atual. */
export const RESTART_TRACK_AFTER_SECONDS = 3;

const CROSSFADE_STORAGE_KEY = 'slowcore:crossfade:v1';
const LOUDNESS_NORM_STORAGE_KEY = 'slowcore:loudness-norm:v1';

export interface PreparedQueueItem {
  readonly itemId: string;
  readonly fileName: string;
  readonly buffer: AudioBuffer;
  readonly analysis: CachedTrackAnalysis;
  readonly embeddedLyrics: EmbeddedLyricsData | null;
}

export function buildExportFilename(
  originalName: string,
  presetId: PresetId,
  ambienceId: AmbiencePresetId | null = null,
  secondAmbienceId: AmbiencePresetId | null = null,
): string {
  const base = originalName
    .replace(/\.[^.]+$/, '')
    .trim()
    .replace(/[<>:"/\\|?*]+/g, '-')
    .replace(/\s+/g, '-');
  const safeBase = base.length > 0 ? base : 'musica';
  // Fases 6 e 7: a mistura entra no nome (ex.: musica-slowed-reverb+bass-boost+rain.wav)
  const mix = [ambienceId, secondAmbienceId]
    .filter((id): id is AmbiencePresetId => id !== null)
    .map((id) => `+${id}`)
    .join('');
  return `${safeBase}-${presetId}${mix}.wav`;
}

export async function decodeFileAndExtractLyrics(
  file: File,
  adapter: LocalStudioAudioAdapter,
  signal?: AbortSignal,
): Promise<{
  readonly decoded: AudioBuffer;
  readonly embeddedLyrics: EmbeddedLyricsData | null;
}> {
  let embeddedLyrics: EmbeddedLyricsData | null = null;
  let decoded: AudioBuffer;
  if (
    typeof adapter.decodeAudioBuffer === 'function' &&
    typeof file.arrayBuffer === 'function'
  ) {
    const rawBuf = await file.arrayBuffer();
    if (signal?.aborted) {
      throw new Error('Aborted');
    }
    try {
      const { extractEmbeddedLyricsFromArrayBuffer } = await import('./lyrics');
      embeddedLyrics = extractEmbeddedLyricsFromArrayBuffer(rawBuf);
    } catch {
      embeddedLyrics = null;
    }
    decoded = await adapter.decodeAudioBuffer(rawBuf);
  } else {
    decoded = await adapter.decodeAudioFile(file);
    if (signal?.aborted) {
      throw new Error('Aborted');
    }
    if (typeof file.arrayBuffer === 'function') {
      try {
        const rawBuf = await file.arrayBuffer();
        const { extractEmbeddedLyricsFromArrayBuffer } = await import('./lyrics');
        embeddedLyrics = extractEmbeddedLyricsFromArrayBuffer(rawBuf);
      } catch {
        embeddedLyrics = null;
      }
    }
  }
  return { decoded, embeddedLyrics };
}

export function loadLoudnessNormEnabled(): boolean {
  try {
    if (typeof localStorage === 'undefined') return true;
    const raw = localStorage.getItem(LOUDNESS_NORM_STORAGE_KEY);
    if (raw === 'false') return false;
    return true;
  } catch {
    return true;
  }
}

export function saveLoudnessNormEnabled(enabled: boolean): void {
  try {
    if (typeof localStorage === 'undefined') return;
    localStorage.setItem(LOUDNESS_NORM_STORAGE_KEY, String(enabled));
  } catch {
    // Ignore storage quota/access issues
  }
}

export function loadCrossfadeConfig(): CrossfadeConfig {
  try {
    if (typeof localStorage === 'undefined') return DEFAULT_CROSSFADE_CONFIG;
    const raw = localStorage.getItem(CROSSFADE_STORAGE_KEY);
    if (!raw) return DEFAULT_CROSSFADE_CONFIG;
    return sanitizeCrossfadeConfig(JSON.parse(raw) as Partial<CrossfadeConfig>);
  } catch {
    return DEFAULT_CROSSFADE_CONFIG;
  }
}

export function saveCrossfadeConfig(config: CrossfadeConfig): void {
  try {
    if (typeof localStorage === 'undefined') return;
    localStorage.setItem(CROSSFADE_STORAGE_KEY, JSON.stringify(config));
  } catch {
    // Ignore storage quota/access issues
  }
}

export function buildTrackDisplayFileName(track: PersonalPlaylistTrack): string {
  const extMatch = /\.([A-Za-z0-9]{2,5})$/.exec(track.fileName);
  const ext = extMatch ? extMatch[1] : 'm4a';
  const cleanTitle = track.title
    .trim()
    .replace(/[<>:"/\\|?*]+/g, '-')
    .replace(/\s+/g, ' ')
    .slice(0, 90);
  return `${cleanTitle || track.videoId || 'musica'}.${ext}`;
}

export function trackToLazyQueueItem(
  track: PersonalPlaylistTrack,
  uniqueSuffix?: string,
): QueueItem {
  const displayFileName = buildTrackDisplayFileName(track);
  const resolvedThumb = resolveTrackThumbnailUrl(track.thumbnailUrl, track.videoId);
  const itemSuffix = uniqueSuffix ?? String(Date.now());
  return createLazyQueueItem(
    `playlist-${track.id}-${itemSuffix}`,
    displayFileName,
    track.mimeType,
    async (signal?: AbortSignal) => {
      const response = await fetch(track.audioUrl, signal ? { signal } : undefined);
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }
      const blob = await response.blob();
      return new File([blob], displayFileName, {
        type: track.mimeType || blob.type || 'audio/mp4',
      });
    },
    {
      trackId: track.id,
      author: track.author || undefined,
      thumbnailUrl: resolvedThumb || undefined,
      videoId: track.videoId || undefined,
    },
  );
}
