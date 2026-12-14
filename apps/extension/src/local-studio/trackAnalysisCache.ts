import type { SpectralProfile } from '@slowcore/audio-presets';
import { measureLoudnessAndPeak } from '../audio/rainTextures.js';
import type { AudioBufferLike } from '../audio/wavEncoder.js';
import type { LocalStudioAudioAdapter } from './localPlayer.js';
import type { QueueItem } from './playlistQueue.js';

export const TRACK_ANALYSIS_STORAGE_KEY = 'slowcore:track-analysis-cache:v2';
export const MAX_CACHED_TRACK_ANALYSES = 160;
const MIN_CACHEABLE_FILE_BYTES = 1024;

export interface CachedTrackAnalysis {
  readonly bpm: number | null;
  readonly spectral: SpectralProfile | null;
  readonly waveformPeaks: readonly number[];
  readonly loudnessLufs: number | null;
  readonly peakLinear?: number | null;
  readonly durationSeconds: number;
  readonly updatedAtMs: number;
}

interface StoredTrackAnalysisRecord {
  readonly entries: Record<string, CachedTrackAnalysis>;
}

function canUseLocalStorage(): boolean {
  try {
    return typeof localStorage !== 'undefined' && typeof localStorage.getItem === 'function';
  } catch {
    return false;
  }
}

function readAllEntries(): Record<string, CachedTrackAnalysis> {
  if (!canUseLocalStorage()) return {};
  try {
    const raw = localStorage.getItem(TRACK_ANALYSIS_STORAGE_KEY);
    if (!raw) return {};
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {};
    const entriesObj = (parsed as StoredTrackAnalysisRecord).entries;
    if (!entriesObj || typeof entriesObj !== 'object' || Array.isArray(entriesObj)) return {};
    const clean: Record<string, CachedTrackAnalysis> = {};
    for (const [key, val] of Object.entries(entriesObj)) {
      if (!val || typeof val !== 'object') continue;
      const rec = val as unknown as Record<string, unknown>;
      if (!Array.isArray(rec.waveformPeaks)) continue;
      const durationSeconds =
        typeof rec.durationSeconds === 'number' && Number.isFinite(rec.durationSeconds)
          ? rec.durationSeconds
          : 0;
      if (durationSeconds <= 0) continue;
      clean[key] = {
        bpm:
          typeof rec.bpm === 'number' && Number.isFinite(rec.bpm) ? Math.round(rec.bpm) : null,
        spectral:
          rec.spectral && typeof rec.spectral === 'object'
            ? (rec.spectral as SpectralProfile)
            : null,
        waveformPeaks: rec.waveformPeaks.filter(
          (n): n is number => typeof n === 'number' && Number.isFinite(n),
        ),
        loudnessLufs:
          typeof rec.loudnessLufs === 'number' && Number.isFinite(rec.loudnessLufs)
            ? rec.loudnessLufs
            : null,
        peakLinear:
          typeof rec.peakLinear === 'number' &&
          Number.isFinite(rec.peakLinear) &&
          rec.peakLinear >= 0
            ? rec.peakLinear
            : null,
        durationSeconds,
        updatedAtMs:
          typeof rec.updatedAtMs === 'number' && Number.isFinite(rec.updatedAtMs)
            ? rec.updatedAtMs
            : 0,
      };
    }
    return clean;
  } catch {
    return {};
  }
}

function writeAllEntries(entries: Record<string, CachedTrackAnalysis>): void {
  if (!canUseLocalStorage()) return;
  try {
    const ordered = Object.entries(entries)
      .sort((a, b) => b[1].updatedAtMs - a[1].updatedAtMs)
      .slice(0, MAX_CACHED_TRACK_ANALYSES);
    const compacted: Record<string, CachedTrackAnalysis> = {};
    for (const [k, v] of ordered) {
      compacted[k] = v;
    }
    localStorage.setItem(TRACK_ANALYSIS_STORAGE_KEY, JSON.stringify({ entries: compacted }));
  } catch {
    // Armazenamento cheio ou bloqueado: ignorar com segurança
  }
}

export function buildTrackAnalysisKey(
  source: File | QueueItem,
  resolvedFile?: File,
): string | null {
  if (!(source instanceof File) && source.trackId) {
    return `track:${source.trackId}`;
  }
  const file = resolvedFile ?? (source instanceof File ? source : source.file);
  if (!file || !Number.isFinite(file.size) || file.size < MIN_CACHEABLE_FILE_BYTES) {
    return null;
  }
  return `file:${file.name}:${file.size}:${file.lastModified}`;
}

export function readTrackAnalysis(key: string): CachedTrackAnalysis | null {
  if (!key) return null;
  const entries = readAllEntries();
  return entries[key] ?? null;
}

export function writeTrackAnalysis(key: string, entry: CachedTrackAnalysis): void {
  if (!key) return;
  const entries = readAllEntries();
  entries[key] = entry;
  writeAllEntries(entries);
}

export function clearTrackAnalysisCache(): void {
  if (!canUseLocalStorage()) return;
  try {
    localStorage.removeItem(TRACK_ANALYSIS_STORAGE_KEY);
  } catch {
    // Ignore
  }
}

export function computeBufferLoudnessAndPeak(buffer: AudioBufferLike): {
  readonly loudnessLufs: number | null;
  readonly peakLinear: number | null;
} {
  try {
    if (!buffer || buffer.numberOfChannels <= 0 || buffer.length <= 0) {
      return { loudnessLufs: null, peakLinear: null };
    }
    const channels: Float32Array[] = [];
    for (let ch = 0; ch < buffer.numberOfChannels; ch++) {
      const channelData = buffer.getChannelData(ch);
      if (!channelData || channelData.length === 0) {
        return { loudnessLufs: null, peakLinear: null };
      }
      channels.push(channelData);
    }
    const { lufs, peakLinear } = measureLoudnessAndPeak(channels, buffer.sampleRate);
    return {
      loudnessLufs: Number.isFinite(lufs) ? lufs : null,
      peakLinear: Number.isFinite(peakLinear) && peakLinear >= 0 ? peakLinear : null,
    };
  } catch {
    return { loudnessLufs: null, peakLinear: null };
  }
}

export function computeBufferLoudnessLufs(buffer: AudioBufferLike): number | null {
  return computeBufferLoudnessAndPeak(buffer).loudnessLufs;
}

export function resolveTrackAnalysis(
  key: string | null,
  buffer: AudioBufferLike,
  adapter: Pick<LocalStudioAudioAdapter, 'estimateBpm' | 'analyzeSpectral' | 'extractWaveform'>,
  waveformBuckets = 100,
): CachedTrackAnalysis {
  const durationSeconds =
    buffer.sampleRate > 0 && Number.isFinite(buffer.length / buffer.sampleRate)
      ? buffer.length / buffer.sampleRate
      : 0;
  if (key) {
    const cached = readTrackAnalysis(key);
    if (
      cached &&
      Math.abs(cached.durationSeconds - durationSeconds) < 2 &&
      cached.waveformPeaks.length === waveformBuckets
    ) {
      return cached;
    }
  }

  const bpmResult = adapter.estimateBpm(buffer);
  const spectral = adapter.analyzeSpectral?.(buffer) ?? null;
  const waveformPeaks = adapter.extractWaveform(buffer, waveformBuckets);
  const { loudnessLufs, peakLinear } = computeBufferLoudnessAndPeak(buffer);

  const entry: CachedTrackAnalysis = {
    bpm: bpmResult.bpm,
    spectral,
    waveformPeaks,
    loudnessLufs,
    peakLinear,
    durationSeconds,
    updatedAtMs: Date.now(),
  };

  if (key) {
    writeTrackAnalysis(key, entry);
  }
  return entry;
}
