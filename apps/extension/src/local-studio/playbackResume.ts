import {
  clampAudioSettings,
  getPresetById,
  isAmbiencePresetId,
  isOfficialPresetId,
  type AmbiencePresetId,
  type AudioSettings,
  type OfficialPresetId,
} from '@slowcore/audio-presets';
import type { PersonalPlaylistTrack } from '../android/androidBridge.js';
import {
  normalizeSection,
  type LoopSection,
  type LoopState,
} from '../shared/loopRange';
import {
  getCurrentItem,
  isQueueShuffled,
  type PlaylistQueueState,
  type QueueItem,
} from './playlistQueue';

export const PLAYBACK_RESUME_VERSION = 1;
export const PLAYBACK_RESUME_SAVE_INTERVAL_MS = 5_000;
export const MAX_RESUME_QUEUE_ITEMS = 500;
export const RESUME_END_MARGIN_SECONDS = 0.5;

export interface PlaybackResumeEffect {
  readonly mode: 'auto' | 'manual';
  readonly selectedAutoPreset: OfficialPresetId;
  readonly autoAmbienceId: AmbiencePresetId | null;
  readonly autoSecondAmbienceId: AmbiencePresetId | null;
  readonly manualSettings: AudioSettings;
  readonly activeCustomPresetId: string | null;
}

export interface PlaybackResumeSnapshot {
  readonly version: typeof PLAYBACK_RESUME_VERSION;
  readonly queueTrackIds: readonly string[];
  readonly currentTrackId: string;
  readonly currentIndex: number;
  readonly positionSeconds: number;
  readonly shuffled: boolean;
  readonly originalOrderTrackIds?: readonly string[];
  readonly repeatTrack: boolean;
  readonly loopSection?: LoopSection | null;
  readonly loopSectionActive?: boolean;
  readonly effect: PlaybackResumeEffect;
  readonly savedAtMs: number;
}

export interface ResolvedPlaybackResume {
  readonly queueTracks: readonly PersonalPlaylistTrack[];
  readonly currentIndex: number;
  readonly currentTrack: PersonalPlaylistTrack;
  readonly positionSeconds: number;
  readonly shuffled: boolean;
  readonly originalOrderTracks?: readonly PersonalPlaylistTrack[];
  readonly repeatTrack: boolean;
  readonly loopSection: LoopSection | null;
  readonly loopSectionActive: boolean;
  readonly effect: PlaybackResumeEffect;
  readonly currentTrackReplaced: boolean;
  readonly prunedMissingTracks: boolean;
}

export function sanitizeResumeEffect(raw: unknown): PlaybackResumeEffect {
  const defaultSettings = getPresetById('slowed-reverb').settings;
  if (!raw || typeof raw !== 'object') {
    return {
      mode: 'auto',
      selectedAutoPreset: 'slowed-reverb',
      autoAmbienceId: null,
      autoSecondAmbienceId: null,
      manualSettings: defaultSettings,
      activeCustomPresetId: null,
    };
  }
  const obj = raw as Record<string, unknown>;
  const mode = obj.mode === 'manual' ? 'manual' : 'auto';
  const selectedAutoPreset =
    typeof obj.selectedAutoPreset === 'string' && isOfficialPresetId(obj.selectedAutoPreset)
      ? obj.selectedAutoPreset
      : 'slowed-reverb';
  const autoAmbienceId =
    typeof obj.autoAmbienceId === 'string' && isAmbiencePresetId(obj.autoAmbienceId)
      ? obj.autoAmbienceId
      : null;
  const autoSecondAmbienceId =
    autoAmbienceId !== null &&
    typeof obj.autoSecondAmbienceId === 'string' &&
    isAmbiencePresetId(obj.autoSecondAmbienceId) &&
    obj.autoSecondAmbienceId !== autoAmbienceId
      ? obj.autoSecondAmbienceId
      : null;
  const rawManual =
    obj.manualSettings && typeof obj.manualSettings === 'object'
      ? (obj.manualSettings as Partial<AudioSettings>)
      : {};
  const manualSettings = clampAudioSettings({
    ...defaultSettings,
    ...rawManual,
  });
  const activeCustomPresetId =
    typeof obj.activeCustomPresetId === 'string' && obj.activeCustomPresetId.trim()
      ? obj.activeCustomPresetId.trim()
      : null;

  return {
    mode,
    selectedAutoPreset,
    autoAmbienceId,
    autoSecondAmbienceId,
    manualSettings,
    activeCustomPresetId,
  };
}

function roundTenthSeconds(value: number): number {
  if (!Number.isFinite(value) || value <= 0) return 0;
  return Math.round(value * 10) / 10;
}

export function buildPlaybackResumeSnapshot(input: {
  readonly queue: PlaylistQueueState;
  readonly positionSeconds: number;
  readonly loopState: LoopState;
  readonly effect: PlaybackResumeEffect;
  readonly nowMs?: number;
}): PlaybackResumeSnapshot | null {
  const currentItem = getCurrentItem(input.queue);
  const currentTrackId = currentItem?.trackId?.trim() ?? '';
  if (!currentTrackId) {
    // Arquivo aberto avulso do aparelho não entra no "Continuar de onde parou"
    return null;
  }

  const queueTrackIds: string[] = [];
  let filteredCurrentIndex = -1;
  for (const item of input.queue.items) {
    const trackId = item.trackId?.trim() ?? '';
    if (!trackId) continue;
    if (queueTrackIds.length >= MAX_RESUME_QUEUE_ITEMS) break;
    if (item === currentItem || (filteredCurrentIndex < 0 && item.id === currentItem?.id)) {
      filteredCurrentIndex = queueTrackIds.length;
    }
    queueTrackIds.push(trackId);
  }

  if (queueTrackIds.length === 0 || filteredCurrentIndex < 0) {
    return null;
  }

  const shuffled = isQueueShuffled(input.queue) && queueTrackIds.length > 1;
  let originalOrderTrackIds: string[] | undefined;
  if (shuffled && input.queue.originalOrder) {
    const ids = input.queue.originalOrder
      .map((item) => item.trackId?.trim() ?? '')
      .filter((id) => id.length > 0)
      .slice(0, MAX_RESUME_QUEUE_ITEMS);
    if (ids.length > 0) {
      originalOrderTrackIds = ids;
    }
  }

  const normalizedSection = input.loopState.section
    ? normalizeSection(input.loopState.section.start, input.loopState.section.end)
    : null;

  return {
    version: PLAYBACK_RESUME_VERSION,
    queueTrackIds,
    currentTrackId,
    currentIndex: filteredCurrentIndex,
    positionSeconds: roundTenthSeconds(input.positionSeconds),
    shuffled,
    ...(originalOrderTrackIds ? { originalOrderTrackIds } : {}),
    repeatTrack: Boolean(input.loopState.repeatTrack),
    ...(normalizedSection
      ? {
          loopSection: normalizedSection,
          loopSectionActive: Boolean(input.loopState.sectionActive),
        }
      : {}),
    effect: sanitizeResumeEffect(input.effect),
    savedAtMs:
      typeof input.nowMs === 'number' && Number.isFinite(input.nowMs) && input.nowMs > 0
        ? Math.floor(input.nowMs)
        : Date.now(),
  };
}

function parseTrackIdList(raw: unknown): string[] | null {
  if (!Array.isArray(raw)) return null;
  const list: string[] = [];
  for (const entry of raw) {
    if (typeof entry !== 'string') return null;
    const clean = entry.trim();
    if (!clean) return null;
    list.push(clean);
    if (list.length >= MAX_RESUME_QUEUE_ITEMS) break;
  }
  return list;
}

export function parsePlaybackResumeJson(
  raw: string | null | undefined,
): PlaybackResumeSnapshot | null {
  if (typeof raw !== 'string' || !raw.trim()) return null;
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!parsed || typeof parsed !== 'object') return null;
  const obj = parsed as Record<string, unknown>;
  if (obj.version !== PLAYBACK_RESUME_VERSION) return null;

  const queueTrackIds = parseTrackIdList(obj.queueTrackIds);
  if (!queueTrackIds || queueTrackIds.length === 0) return null;

  const currentTrackId = typeof obj.currentTrackId === 'string' ? obj.currentTrackId.trim() : '';
  if (!currentTrackId) return null;

  const rawPos = obj.positionSeconds;
  if (typeof rawPos !== 'number' || !Number.isFinite(rawPos) || rawPos < 0) {
    return null;
  }

  const rawIdx = typeof obj.currentIndex === 'number' && Number.isInteger(obj.currentIndex)
    ? obj.currentIndex
    : 0;
  const currentIndex = Math.min(Math.max(0, rawIdx), queueTrackIds.length - 1);

  const originalOrderTrackIds =
    obj.shuffled === true && obj.originalOrderTrackIds !== undefined
      ? (parseTrackIdList(obj.originalOrderTrackIds) ?? undefined)
      : undefined;

  let loopSection: LoopSection | null = null;
  if (obj.loopSection && typeof obj.loopSection === 'object') {
    const sec = obj.loopSection as Record<string, unknown>;
    if (typeof sec.start === 'number' && typeof sec.end === 'number') {
      loopSection = normalizeSection(sec.start, sec.end);
    }
  }

  const savedAtMs =
    typeof obj.savedAtMs === 'number' && Number.isFinite(obj.savedAtMs) && obj.savedAtMs > 0
      ? Math.floor(obj.savedAtMs)
      : 0;

  return {
    version: PLAYBACK_RESUME_VERSION,
    queueTrackIds,
    currentTrackId,
    currentIndex,
    positionSeconds: roundTenthSeconds(rawPos),
    shuffled: Boolean(obj.shuffled),
    ...(originalOrderTrackIds && originalOrderTrackIds.length > 0
      ? { originalOrderTrackIds }
      : {}),
    repeatTrack: Boolean(obj.repeatTrack),
    ...(loopSection
      ? {
          loopSection,
          loopSectionActive: Boolean(obj.loopSectionActive),
        }
      : {}),
    effect: sanitizeResumeEffect(obj.effect),
    savedAtMs,
  };
}

export function resolvePlaybackResume(
  rawOrSnapshot: string | PlaybackResumeSnapshot | null | undefined,
  availableTracks: readonly PersonalPlaylistTrack[],
): ResolvedPlaybackResume | null {
  const snapshot =
    typeof rawOrSnapshot === 'string'
      ? parsePlaybackResumeJson(rawOrSnapshot)
      : rawOrSnapshot ?? null;
  if (!snapshot || availableTracks.length === 0) return null;

  const tracksById = new Map<string, PersonalPlaylistTrack>();
  for (const track of availableTracks) {
    tracksById.set(track.id, track);
  }

  const surviving: Array<{
    readonly origIdx: number;
    readonly track: PersonalPlaylistTrack;
  }> = [];
  for (let i = 0; i < snapshot.queueTrackIds.length; i += 1) {
    const id = snapshot.queueTrackIds[i]!;
    const track = tracksById.get(id);
    if (track) {
      surviving.push({ origIdx: i, track });
    }
  }

  if (surviving.length === 0) {
    return null;
  }

  let matchedNewIdx = surviving.findIndex(
    (entry) => entry.origIdx === snapshot.currentIndex && entry.track.id === snapshot.currentTrackId,
  );
  if (matchedNewIdx < 0) {
    matchedNewIdx = surviving.findIndex((entry) => entry.track.id === snapshot.currentTrackId);
  }

  const currentTrackReplaced = matchedNewIdx < 0;
  let resolvedIndex = matchedNewIdx;
  if (resolvedIndex < 0) {
    const afterIdx = surviving.findIndex((entry) => entry.origIdx > snapshot.currentIndex);
    resolvedIndex = afterIdx >= 0 ? afterIdx : surviving.length - 1;
  }

  const queueTracks = surviving.map((entry) => entry.track);
  const currentTrack = queueTracks[resolvedIndex]!;
  const shuffled = Boolean(snapshot.shuffled) && queueTracks.length > 1;

  let originalOrderTracks: PersonalPlaylistTrack[] | undefined;
  if (shuffled) {
    const neededCountById = new Map<string, number>();
    for (const track of queueTracks) {
      neededCountById.set(track.id, (neededCountById.get(track.id) ?? 0) + 1);
    }
    const usedCountById = new Map<string, number>();
    const restoredOriginal: PersonalPlaylistTrack[] = [];

    for (const id of snapshot.originalOrderTrackIds ?? []) {
      const track = tracksById.get(id);
      const needed = neededCountById.get(id) ?? 0;
      const used = usedCountById.get(id) ?? 0;
      if (track && used < needed) {
        usedCountById.set(id, used + 1);
        restoredOriginal.push(track);
      }
    }

    for (const track of queueTracks) {
      const needed = neededCountById.get(track.id) ?? 0;
      const used = usedCountById.get(track.id) ?? 0;
      if (used < needed) {
        usedCountById.set(track.id, used + 1);
        restoredOriginal.push(track);
      }
    }

    if (restoredOriginal.length > 0) {
      originalOrderTracks = restoredOriginal;
    }
  }

  return {
    queueTracks,
    currentIndex: resolvedIndex,
    currentTrack,
    positionSeconds: currentTrackReplaced ? 0 : snapshot.positionSeconds,
    shuffled,
    ...(originalOrderTracks ? { originalOrderTracks } : {}),
    repeatTrack: snapshot.repeatTrack,
    loopSection: currentTrackReplaced ? null : (snapshot.loopSection ?? null),
    loopSectionActive: currentTrackReplaced ? false : Boolean(snapshot.loopSectionActive),
    effect: snapshot.effect,
    currentTrackReplaced,
    prunedMissingTracks: queueTracks.length < snapshot.queueTrackIds.length,
  };
}

export function clampResumePosition(positionSeconds: number, durationSeconds: number): number {
  if (!Number.isFinite(positionSeconds) || positionSeconds <= 0) return 0;
  if (!Number.isFinite(durationSeconds) || durationSeconds <= RESUME_END_MARGIN_SECONDS) {
    return 0;
  }
  if (positionSeconds >= durationSeconds - RESUME_END_MARGIN_SECONDS) {
    return 0;
  }
  return positionSeconds;
}

/**
 * Reconstrói a fila mantendo exatamente as mesmas instâncias de `QueueItem` entre
 * `items` e `originalOrder`, para `unshuffleQueue` funcionar ao desligar o aleatório.
 */
export function buildRestoredQueueState(
  resolved: ResolvedPlaybackResume,
  createItem: (track: PersonalPlaylistTrack, uniqueKey: string) => QueueItem,
): PlaylistQueueState {
  const items = resolved.queueTracks.map((track, index) =>
    createItem(track, `restore-${index}`),
  );
  if (!resolved.shuffled || !resolved.originalOrderTracks || items.length <= 1) {
    return {
      items,
      currentIndex: resolved.currentIndex,
    };
  }

  const poolByTrackId = new Map<string, QueueItem[]>();
  for (const item of items) {
    const id = item.trackId ?? '';
    const list = poolByTrackId.get(id);
    if (list) {
      list.push(item);
    } else {
      poolByTrackId.set(id, [item]);
    }
  }

  const originalOrder: QueueItem[] = [];
  for (const track of resolved.originalOrderTracks) {
    const pool = poolByTrackId.get(track.id);
    const matched = pool?.shift();
    if (matched) {
      originalOrder.push(matched);
    }
  }
  for (const item of items) {
    if (!originalOrder.includes(item)) {
      originalOrder.push(item);
    }
  }

  return {
    items,
    currentIndex: resolved.currentIndex,
    originalOrder,
  };
}

export function serializeStableResumeKey(snapshot: PlaybackResumeSnapshot): string {
  const { savedAtMs: _ignored, ...rest } = snapshot;
  return JSON.stringify(rest);
}
