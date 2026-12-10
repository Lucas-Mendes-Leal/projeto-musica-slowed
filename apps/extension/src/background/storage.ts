import {
  clampAudioSettings,
  TEXTURE_FIELDS,
  combinePresets,
  getPresetById,
  isAmbiencePresetId,
  isCustomPresetFamily,
  isPresetId,
  isSpeedPresetId,
  parsePresetJson,
  PresetValidationError,
  type AmbiencePresetId,
  type AudioSettings,
  type CustomPreset,
  type CustomPresetFamily,
  type PresetId,
  stripAmbienceTags,
} from '@slowcore/audio-presets';
import type {
  ExtensionStorageState,
  RememberedVideoEntry,
  ResolvedVideoSettingsResponse,
} from '../shared/messages.js';
import { loopForStorage, type LoopState } from '../shared/loopRange.js';

export const STORAGE_KEY = 'slowcore_studio_state_v1';
export const MAX_REMEMBERED_VIDEOS = 500;

export interface StorageAreaLike {
  get(keys?: string | string[] | null): Promise<Record<string, unknown>>;
  set(items: Record<string, unknown>): Promise<void>;
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function createDefaultStorageState(): ExtensionStorageState {
  return {
    activeSettings: getPresetById('normal').settings,
    lastActivePresetId: 'slowed-reverb',
    lastActiveAmbienceId: null,
    lastActiveSecondAmbienceId: null,
    activeCustomPresetId: null,
    perVideoSettings: {},
    customPresets: [],
  };
}

export function prunePerVideoSettings(
  entries: Record<string, RememberedVideoEntry>,
  maxEntries: number = MAX_REMEMBERED_VIDEOS,
): Record<string, RememberedVideoEntry> {
  if (maxEntries <= 0) {
    return {};
  }

  const sorted = Object.entries(entries)
    .filter(
      ([key, entry]) =>
        key.trim().length > 0 &&
        entry !== null &&
        typeof entry === 'object' &&
        Number.isFinite(entry.updatedAt),
    )
    .sort(([, a], [, b]) => b.updatedAt - a.updatedAt)
    .slice(0, maxEntries);

  const result: Record<string, RememberedVideoEntry> = {};
  for (const [key, entry] of sorted) {
    result[key] = entry;
  }
  return result;
}

/**
 * Aplica um pedaço de configuração sobre a atual. Um preset novo inteiro (com `presetId`)
 * chega sem `ambienceId` quando não tem mistura: nesse caso a mistura antiga não pode
 * "grudar" nele (Fase 6).
 */
export function mergeSettingsPatch(
  current: AudioSettings,
  patch: Partial<AudioSettings>,
): AudioSettings {
  const merged: Partial<AudioSettings> = { ...current, ...patch };
  // Um preset novo chega inteiro: campos opcionais que ele não traz (mistura, fita, chuva)
  // não podem sobrar do preset anterior.
  if (patch.presetId !== undefined) {
    if (!('ambienceId' in patch)) merged.ambienceId = null;
    if (!('secondAmbienceId' in patch)) merged.secondAmbienceId = null;
    for (const field of TEXTURE_FIELDS) {
      if (!(field in patch)) delete merged[field];
    }
  }
  return clampAudioSettings(merged);
}

export interface LastActiveSelection {
  readonly lastActivePresetId: Exclude<PresetId, 'normal'>;
  readonly lastActiveAmbienceId: AmbiencePresetId | null;
  readonly lastActiveSecondAmbienceId: AmbiencePresetId | null;
}

/** Guarda o último preset (e a mistura) ligado, para o atalho Ligar voltar nele. */
export function resolveLastActive(
  next: AudioSettings,
  previous: Pick<
    ExtensionStorageState,
    'lastActivePresetId' | 'lastActiveAmbienceId' | 'lastActiveSecondAmbienceId'
  >,
): LastActiveSelection {
  if (next.enabled && next.presetId !== 'normal') {
    return {
      lastActivePresetId: next.presetId,
      lastActiveAmbienceId: next.ambienceId ?? null,
      lastActiveSecondAmbienceId: next.secondAmbienceId ?? null,
    };
  }
  return {
    lastActivePresetId: previous.lastActivePresetId,
    lastActiveAmbienceId: previous.lastActiveAmbienceId ?? null,
    lastActiveSecondAmbienceId: previous.lastActiveSecondAmbienceId ?? null,
  };
}

export function sanitizeLastActiveAmbienceId(raw: unknown): AmbiencePresetId | null {
  return isAmbiencePresetId(raw) ? raw : null;
}

export function computeToggledSettings(
  current: AudioSettings,
  lastActivePresetId: Exclude<PresetId, 'normal'>,
  lastActiveAmbienceId: AmbiencePresetId | null = null,
  lastActiveSecondAmbienceId: AmbiencePresetId | null = null,
): AudioSettings {
  const safeCurrent = clampAudioSettings(current);
  const isCurrentlyActive = safeCurrent.enabled && safeCurrent.presetId !== 'normal';

  if (isCurrentlyActive) {
    return clampAudioSettings({
      ...safeCurrent,
      enabled: false,
    });
  }

  if (safeCurrent.presetId === 'normal') {
    if (lastActiveAmbienceId !== null && isSpeedPresetId(lastActivePresetId)) {
      return combinePresets(lastActivePresetId, lastActiveAmbienceId, lastActiveSecondAmbienceId);
    }
    return getPresetById(lastActivePresetId).settings;
  }

  return clampAudioSettings({
    ...safeCurrent,
    enabled: true,
  });
}

export function computeNextQuickPreset(current: AudioSettings): AudioSettings {
  const safeCurrent = clampAudioSettings(current);
  if (safeCurrent.enabled && safeCurrent.presetId === 'slowed-reverb') {
    return getPresetById('nightcore').settings;
  }
  return getPresetById('slowed-reverb').settings;
}

export function sanitizeCustomPresetRecord(raw: unknown): CustomPreset | null {
  if (!isPlainObject(raw)) {
    return null;
  }
  if (typeof raw.id !== 'string' || raw.id.trim().length === 0) {
    return null;
  }
  if (typeof raw.name !== 'string') {
    return null;
  }
  const trimmedName = raw.name.trim();
  if (trimmedName.length < 1 || trimmedName.length > 60) {
    return null;
  }
  if (!isPlainObject(raw.settings)) {
    return null;
  }

  const createdAt =
    typeof raw.createdAt === 'string' && !Number.isNaN(Date.parse(raw.createdAt))
      ? new Date(raw.createdAt).toISOString()
      : new Date().toISOString();
  const family: CustomPresetFamily | undefined = isCustomPresetFamily(raw.family)
    ? raw.family
    : undefined;

  return {
    id: raw.id.trim(),
    name: trimmedName,
    ...(family !== undefined ? { family } : {}),
    createdAt,
    settings: clampAudioSettings(
      stripAmbienceTags(clampAudioSettings(raw.settings as Partial<AudioSettings>)),
    ),
  };
}

export function normalizeCustomPresetInput(preset: CustomPreset): CustomPreset {
  const trimmedId = typeof preset.id === 'string' ? preset.id.trim() : '';
  const trimmedName = typeof preset.name === 'string' ? preset.name.trim() : '';
  if (!trimmedId) {
    throw new PresetValidationError('O preset personalizado precisa de um id válido.');
  }
  if (trimmedName.length < 1 || trimmedName.length > 60) {
    throw new PresetValidationError(
      'O nome do preset personalizado deve ter entre 1 e 60 caracteres.',
    );
  }

  const createdAt =
    typeof preset.createdAt === 'string' && !Number.isNaN(Date.parse(preset.createdAt))
      ? new Date(preset.createdAt).toISOString()
      : new Date().toISOString();
  const family: CustomPresetFamily | undefined = isCustomPresetFamily(preset.family)
    ? preset.family
    : undefined;

  return {
    id: trimmedId,
    name: trimmedName,
    ...(family !== undefined ? { family } : {}),
    createdAt,
    // Etapa 7.7: personalizado salvo nunca guarda marca de mistura (o som já fica nele)
    settings: clampAudioSettings(stripAmbienceTags({ ...preset.settings, presetId: 'custom' })),
  };
}

export function resolveNextActiveCustomPresetId(
  nextSettings: AudioSettings,
  customPresets: readonly CustomPreset[],
  requestedId: string | null | undefined,
  currentId: string | null | undefined,
): string | null {
  if (nextSettings.presetId !== 'custom') {
    return null;
  }
  const candidate = requestedId === undefined ? currentId ?? null : requestedId;
  if (typeof candidate !== 'string' || candidate.trim().length === 0) {
    return null;
  }
  const trimmed = candidate.trim();
  return customPresets.some((p) => p.id === trimmed) ? trimmed : null;
}

function sanitizeState(
  rawState: unknown,
  maxRememberedVideos: number,
): ExtensionStorageState {
  const fallback = createDefaultStorageState();
  if (!isPlainObject(rawState)) {
    return fallback;
  }

  const activeSettings = isPlainObject(rawState.activeSettings)
    ? clampAudioSettings(rawState.activeSettings as Partial<AudioSettings>)
    : fallback.activeSettings;

  const rawLastPreset = rawState.lastActivePresetId;
  const lastActivePresetId: Exclude<PresetId, 'normal'> =
    typeof rawLastPreset === 'string' &&
    isPresetId(rawLastPreset) &&
    rawLastPreset !== 'normal'
      ? rawLastPreset
      : fallback.lastActivePresetId;
  const lastActiveAmbienceId = sanitizeLastActiveAmbienceId(rawState.lastActiveAmbienceId);
  const lastActiveSecondAmbienceId = sanitizeLastActiveAmbienceId(
    rawState.lastActiveSecondAmbienceId,
  );

  const perVideoRaw: Record<string, RememberedVideoEntry> = {};
  if (isPlainObject(rawState.perVideoSettings)) {
    for (const [key, value] of Object.entries(rawState.perVideoSettings)) {
      if (!isPlainObject(value) || !isPlainObject(value.settings)) {
        continue;
      }
      const videoKey =
        typeof value.videoKey === 'string' && value.videoKey.trim().length > 0
          ? value.videoKey.trim()
          : key.trim();
      if (!videoKey) {
        continue;
      }
      const updatedAt =
        typeof value.updatedAt === 'number' && Number.isFinite(value.updatedAt)
          ? value.updatedAt
          : 0;
      const title =
        typeof value.title === 'string' && value.title.trim().length > 0
          ? value.title.trim()
          : undefined;

      perVideoRaw[videoKey] = {
        videoKey,
        ...(title !== undefined ? { title } : {}),
        settings: clampAudioSettings(value.settings as Partial<AudioSettings>),
        updatedAt,
        ...withLoop(loopForStorage(value.loop)),
      };
    }
  }

  const customPresets: CustomPreset[] = [];
  if (Array.isArray(rawState.customPresets)) {
    for (const item of rawState.customPresets) {
      const sanitized = sanitizeCustomPresetRecord(item);
      if (sanitized) {
        customPresets.push(sanitized);
      }
    }
  }

  const activeCustomPresetId = resolveNextActiveCustomPresetId(
    activeSettings,
    customPresets,
    typeof rawState.activeCustomPresetId === 'string' ? rawState.activeCustomPresetId : null,
    null,
  );

  return {
    activeSettings,
    lastActivePresetId,
    lastActiveAmbienceId,
    lastActiveSecondAmbienceId,
    activeCustomPresetId,
    perVideoSettings: prunePerVideoSettings(perVideoRaw, maxRememberedVideos),
    customPresets,
  };
}

function withLoop(loop: LoopState | undefined): { loop?: LoopState } {
  return loop !== undefined ? { loop } : {};
}

export class ExtensionStorageRepository {
  private readonly storageArea: StorageAreaLike;
  private readonly maxRememberedVideos: number;

  constructor(
    storageArea: StorageAreaLike,
    maxRememberedVideos: number = MAX_REMEMBERED_VIDEOS,
  ) {
    this.storageArea = storageArea;
    this.maxRememberedVideos = maxRememberedVideos;
  }

  async loadState(): Promise<ExtensionStorageState> {
    const raw = await this.storageArea.get(STORAGE_KEY);
    return sanitizeState(raw[STORAGE_KEY], this.maxRememberedVideos);
  }

  private async saveState(state: ExtensionStorageState): Promise<ExtensionStorageState> {
    const activeSettings = clampAudioSettings(state.activeSettings);
    const cleanState: ExtensionStorageState = {
      activeSettings,
      lastActivePresetId: state.lastActivePresetId,
      lastActiveAmbienceId: state.lastActiveAmbienceId ?? null,
      lastActiveSecondAmbienceId: state.lastActiveSecondAmbienceId ?? null,
      activeCustomPresetId: resolveNextActiveCustomPresetId(
        activeSettings,
        state.customPresets,
        state.activeCustomPresetId ?? null,
        null,
      ),
      perVideoSettings: prunePerVideoSettings(
        state.perVideoSettings,
        this.maxRememberedVideos,
      ),
      customPresets: state.customPresets,
    };
    await this.storageArea.set({ [STORAGE_KEY]: cleanState });
    return cleanState;
  }

  async setActiveSettings(
    settings: Partial<AudioSettings>,
    requestedCustomPresetId?: string | null,
  ): Promise<ExtensionStorageState> {
    const state = await this.loadState();
    const nextSettings = mergeSettingsPatch(state.activeSettings, settings);
    const lastActive = resolveLastActive(nextSettings, state);

    const activeCustomPresetId = resolveNextActiveCustomPresetId(
      nextSettings,
      state.customPresets,
      requestedCustomPresetId,
      state.activeCustomPresetId,
    );

    return this.saveState({
      ...state,
      ...lastActive,
      activeSettings: nextSettings,
      activeCustomPresetId,
    });
  }

  async rememberVideoSettings(
    videoKey: string,
    settings: Partial<AudioSettings>,
    title?: string,
    now: number = Date.now(),
    loop?: LoopState,
  ): Promise<ExtensionStorageState> {
    const trimmedKey = videoKey.trim();
    if (!trimmedKey) {
      throw new Error('videoKey inválido para salvar preferência por música.');
    }

    const state = await this.loadState();
    const nextSettings = mergeSettingsPatch(state.activeSettings, settings);
    const cleanTitle =
      typeof title === 'string' && title.trim().length > 0 ? title.trim() : undefined;

    const updatedEntries: Record<string, RememberedVideoEntry> = {
      ...state.perVideoSettings,
      [trimmedKey]: {
        videoKey: trimmedKey,
        ...(cleanTitle !== undefined ? { title: cleanTitle } : {}),
        settings: nextSettings,
        updatedAt: now,
        // sem `loop` na chamada, mantém a repetição que já estava lembrada
        ...withLoop(loop !== undefined ? loopForStorage(loop) : state.perVideoSettings[trimmedKey]?.loop),
      },
    };

    return this.saveState({
      ...state,
      ...resolveLastActive(nextSettings, state),
      perVideoSettings: prunePerVideoSettings(updatedEntries, this.maxRememberedVideos),
    });
  }

  /** Fase 10: atualiza só a repetição de uma música já lembrada (nada acontece se não estiver). */
  async rememberVideoLoop(videoKey: string, loop: LoopState): Promise<ExtensionStorageState> {
    const trimmedKey = videoKey.trim();
    const state = await this.loadState();
    const entry = state.perVideoSettings[trimmedKey];
    if (!trimmedKey || !entry) {
      return state;
    }
    const nextEntry: RememberedVideoEntry = {
      videoKey: entry.videoKey,
      ...(entry.title !== undefined ? { title: entry.title } : {}),
      settings: entry.settings,
      updatedAt: entry.updatedAt,
      ...withLoop(loopForStorage(loop)),
    };
    return this.saveState({
      ...state,
      perVideoSettings: { ...state.perVideoSettings, [trimmedKey]: nextEntry },
    });
  }

  async forgetVideoSettings(videoKey: string): Promise<ExtensionStorageState> {
    const trimmedKey = videoKey.trim();
    const state = await this.loadState();
    if (!trimmedKey || !(trimmedKey in state.perVideoSettings)) {
      return state;
    }

    const nextEntries = { ...state.perVideoSettings };
    delete nextEntries[trimmedKey];

    return this.saveState({
      ...state,
      perVideoSettings: nextEntries,
    });
  }

  async resolveSettingsForVideo(
    videoKey: string | null,
  ): Promise<ResolvedVideoSettingsResponse> {
    const state = await this.loadState();
    if (videoKey) {
      const entry = state.perVideoSettings[videoKey];
      if (entry) {
        return {
          settings: clampAudioSettings(entry.settings),
          rememberedForVideo: true,
          ...withLoop(entry.loop),
        };
      }
    }

    return {
      settings: clampAudioSettings(state.activeSettings),
      rememberedForVideo: false,
    };
  }

  async saveCustomPreset(preset: CustomPreset): Promise<ExtensionStorageState> {
    const normalized = normalizeCustomPresetInput(preset);
    const state = await this.loadState();

    const existingIndex = state.customPresets.findIndex((p) => p.id === normalized.id);
    const nextCustomPresets = [...state.customPresets];
    if (existingIndex >= 0) {
      nextCustomPresets[existingIndex] = normalized;
    } else {
      nextCustomPresets.push(normalized);
    }

    return this.saveState({
      ...state,
      customPresets: nextCustomPresets,
    });
  }

  async deleteCustomPreset(id: string): Promise<ExtensionStorageState> {
    const state = await this.loadState();
    const trimmedId = id.trim();
    const nextCustomPresets = state.customPresets.filter((p) => p.id !== trimmedId);
    if (nextCustomPresets.length === state.customPresets.length) {
      return state;
    }

    return this.saveState({
      ...state,
      activeCustomPresetId:
        state.activeCustomPresetId === trimmedId ? null : state.activeCustomPresetId,
      customPresets: nextCustomPresets,
    });
  }

  async importCustomPresets(
    rawJson: string,
  ): Promise<{ state: ExtensionStorageState; importedCount: number }> {
    const envelope = parsePresetJson(rawJson);
    const state = await this.loadState();
    const merged = [...state.customPresets];

    for (const incoming of envelope.presets) {
      const normalized = normalizeCustomPresetInput(incoming);
      const existingIndex = merged.findIndex((p) => p.id === normalized.id);
      if (existingIndex >= 0) {
        merged[existingIndex] = normalized;
      } else {
        merged.push(normalized);
      }
    }

    const saved = await this.saveState({
      ...state,
      customPresets: merged,
    });

    return {
      state: saved,
      importedCount: envelope.presets.length,
    };
  }
}
