import {
  clampAudioSettings,
  getPresetById,
  isPresetId,
  parsePresetJson,
  PresetValidationError,
  type AudioSettings,
  type CustomPreset,
  type PresetId,
} from '@slowcore/audio-presets';
import {
  computeNextQuickPreset,
  computeToggledSettings,
  MAX_REMEMBERED_VIDEOS,
  prunePerVideoSettings,
} from '../background/storage.js';
import type { PopupBridge } from '../popup/api.js';
import type {
  BackgroundMessage,
  BackgroundResponse,
  ExtensionStorageState,
  RememberedVideoEntry,
  ResolvedVideoSettingsResponse,
  TabMediaStatus,
} from '../shared/messages.js';

export const ANDROID_STORAGE_KEY = 'slowcore_studio_android_state_v1';

export interface AndroidStorageState extends ExtensionStorageState {
  readonly rateOnlyMode: boolean;
}

export interface KeyValueStorageLike {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function createDefaultAndroidState(): AndroidStorageState {
  return {
    activeSettings: getPresetById('normal').settings,
    lastActivePresetId: 'slowed-reverb',
    perVideoSettings: {},
    customPresets: [],
    rateOnlyMode: false,
  };
}

function sanitizeCustomPreset(raw: unknown): CustomPreset | null {
  if (!isPlainObject(raw)) return null;
  if (typeof raw.id !== 'string' || raw.id.trim().length === 0) return null;
  if (typeof raw.name !== 'string') return null;
  const trimmedName = raw.name.trim();
  if (trimmedName.length < 1 || trimmedName.length > 60) return null;
  if (!isPlainObject(raw.settings)) return null;

  const createdAt =
    typeof raw.createdAt === 'string' && !Number.isNaN(Date.parse(raw.createdAt))
      ? new Date(raw.createdAt).toISOString()
      : new Date().toISOString();

  return {
    id: raw.id.trim(),
    name: trimmedName,
    createdAt,
    settings: clampAudioSettings(raw.settings as Partial<AudioSettings>),
  };
}

function sanitizeAndroidState(
  rawState: unknown,
  maxRememberedVideos: number,
): AndroidStorageState {
  const fallback = createDefaultAndroidState();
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

  const perVideoRaw: Record<string, RememberedVideoEntry> = {};
  if (isPlainObject(rawState.perVideoSettings)) {
    for (const [key, value] of Object.entries(rawState.perVideoSettings)) {
      if (!isPlainObject(value) || !isPlainObject(value.settings)) continue;
      const videoKey =
        typeof value.videoKey === 'string' && value.videoKey.trim().length > 0
          ? value.videoKey.trim()
          : key.trim();
      if (!videoKey) continue;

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
      };
    }
  }

  const customPresets: CustomPreset[] = [];
  if (Array.isArray(rawState.customPresets)) {
    for (const item of rawState.customPresets) {
      const sanitized = sanitizeCustomPreset(item);
      if (sanitized) customPresets.push(sanitized);
    }
  }

  return {
    activeSettings,
    lastActivePresetId,
    perVideoSettings: prunePerVideoSettings(perVideoRaw, maxRememberedVideos),
    customPresets,
    rateOnlyMode: rawState.rateOnlyMode === true,
  };
}

function createMemoryFallbackStorage(): KeyValueStorageLike {
  const data = new Map<string, string>();
  return {
    getItem: (key) => data.get(key) ?? null,
    setItem: (key, value) => {
      data.set(key, value);
    },
  };
}

function getDefaultStorage(): KeyValueStorageLike {
  try {
    if (typeof localStorage !== 'undefined') {
      return localStorage;
    }
  } catch {
    // Fallback em memoria caso localStorage esteja bloqueado
  }
  return createMemoryFallbackStorage();
}

export class AndroidLocalStorageStore {
  private readonly storage: KeyValueStorageLike;
  private readonly maxRememberedVideos: number;

  constructor(
    storage: KeyValueStorageLike = getDefaultStorage(),
    maxRememberedVideos: number = MAX_REMEMBERED_VIDEOS,
  ) {
    this.storage = storage;
    this.maxRememberedVideos = maxRememberedVideos;
  }

  loadState(): AndroidStorageState {
    try {
      const raw = this.storage.getItem(ANDROID_STORAGE_KEY);
      if (!raw) {
        return createDefaultAndroidState();
      }
      return sanitizeAndroidState(JSON.parse(raw), this.maxRememberedVideos);
    } catch {
      return createDefaultAndroidState();
    }
  }

  private saveState(state: AndroidStorageState): AndroidStorageState {
    const cleanState: AndroidStorageState = {
      activeSettings: clampAudioSettings(state.activeSettings),
      lastActivePresetId: state.lastActivePresetId,
      perVideoSettings: prunePerVideoSettings(
        state.perVideoSettings,
        this.maxRememberedVideos,
      ),
      customPresets: state.customPresets,
      rateOnlyMode: Boolean(state.rateOnlyMode),
    };
    this.storage.setItem(ANDROID_STORAGE_KEY, JSON.stringify(cleanState));
    return cleanState;
  }

  setActiveSettings(settings: Partial<AudioSettings>): AndroidStorageState {
    const state = this.loadState();
    const nextSettings = clampAudioSettings({
      ...state.activeSettings,
      ...settings,
    });
    const lastActivePresetId =
      nextSettings.enabled && nextSettings.presetId !== 'normal'
        ? nextSettings.presetId
        : state.lastActivePresetId;

    return this.saveState({
      ...state,
      activeSettings: nextSettings,
      lastActivePresetId,
    });
  }

  setRateOnlyMode(rateOnlyMode: boolean): AndroidStorageState {
    const state = this.loadState();
    return this.saveState({
      ...state,
      rateOnlyMode,
    });
  }

  rememberVideoSettings(
    videoKey: string,
    settings: Partial<AudioSettings>,
    title?: string,
    now: number = Date.now(),
  ): AndroidStorageState {
    const trimmedKey = videoKey.trim();
    if (!trimmedKey) {
      throw new Error('videoKey inválido para salvar preferência por música.');
    }

    const state = this.loadState();
    const nextSettings = clampAudioSettings({
      ...state.activeSettings,
      ...settings,
    });
    const cleanTitle =
      typeof title === 'string' && title.trim().length > 0 ? title.trim() : undefined;

    const updatedEntries: Record<string, RememberedVideoEntry> = {
      ...state.perVideoSettings,
      [trimmedKey]: {
        videoKey: trimmedKey,
        ...(cleanTitle !== undefined ? { title: cleanTitle } : {}),
        settings: nextSettings,
        updatedAt: now,
      },
    };

    const lastActivePresetId =
      nextSettings.enabled && nextSettings.presetId !== 'normal'
        ? nextSettings.presetId
        : state.lastActivePresetId;

    return this.saveState({
      ...state,
      lastActivePresetId,
      perVideoSettings: prunePerVideoSettings(updatedEntries, this.maxRememberedVideos),
    });
  }

  forgetVideoSettings(videoKey: string): AndroidStorageState {
    const trimmedKey = videoKey.trim();
    const state = this.loadState();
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

  resolveSettingsForVideo(videoKey: string | null): ResolvedVideoSettingsResponse {
    const state = this.loadState();
    if (videoKey) {
      const entry = state.perVideoSettings[videoKey];
      if (entry) {
        return {
          settings: clampAudioSettings(entry.settings),
          rememberedForVideo: true,
        };
      }
    }

    return {
      settings: clampAudioSettings(state.activeSettings),
      rememberedForVideo: false,
    };
  }

  saveCustomPreset(preset: CustomPreset): AndroidStorageState {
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

    const state = this.loadState();
    const createdAt =
      typeof preset.createdAt === 'string' && !Number.isNaN(Date.parse(preset.createdAt))
        ? new Date(preset.createdAt).toISOString()
        : new Date().toISOString();

    const normalized: CustomPreset = {
      id: trimmedId,
      name: trimmedName,
      createdAt,
      settings: clampAudioSettings({ ...preset.settings, presetId: 'custom' }),
    };

    const idx = state.customPresets.findIndex((p) => p.id === normalized.id);
    const nextPresets = [...state.customPresets];
    if (idx >= 0) {
      nextPresets[idx] = normalized;
    } else {
      nextPresets.push(normalized);
    }

    return this.saveState({
      ...state,
      customPresets: nextPresets,
    });
  }

  deleteCustomPreset(id: string): AndroidStorageState {
    const state = this.loadState();
    const trimmed = id.trim();
    const filtered = state.customPresets.filter((p) => p.id !== trimmed);
    if (filtered.length === state.customPresets.length) {
      return state;
    }
    return this.saveState({
      ...state,
      customPresets: filtered,
    });
  }

  importCustomPresets(
    rawJson: string,
  ): { state: AndroidStorageState; importedCount: number } {
    const envelope = parsePresetJson(rawJson);
    const state = this.loadState();
    const merged = [...state.customPresets];

    for (const incoming of envelope.presets) {
      const normalized: CustomPreset = {
        ...incoming,
        settings: clampAudioSettings({ ...incoming.settings, presetId: 'custom' }),
      };
      const idx = merged.findIndex((p) => p.id === normalized.id);
      if (idx >= 0) {
        merged[idx] = normalized;
      } else {
        merged.push(normalized);
      }
    }

    const saved = this.saveState({
      ...state,
      customPresets: merged,
    });

    return {
      state: saved,
      importedCount: envelope.presets.length,
    };
  }
}

function buildUnsupportedStatus(settings: AudioSettings): TabMediaStatus {
  return {
    supported: false,
    platform: null,
    videoKey: null,
    trackTitle: null,
    hasVideoElement: false,
    adPlaying: false,
    audioContextState: 'uninitialized',
    rememberedForVideo: false,
    settings,
  };
}

export function createLocalStoragePopupBridge(
  store: AndroidLocalStorageStore = new AndroidLocalStorageStore(),
): PopupBridge {
  return {
    async send(message: BackgroundMessage): Promise<BackgroundResponse> {
      try {
        switch (message.type) {
          case 'GET_STATE': {
            const state = store.loadState();
            return { state, tabStatus: buildUnsupportedStatus(state.activeSettings) };
          }
          case 'SET_GLOBAL_SETTINGS': {
            const state = store.setActiveSettings(message.settings);
            return { state, tabStatus: buildUnsupportedStatus(state.activeSettings) };
          }
          case 'TOGGLE_ACTIVE_TAB': {
            const current = store.loadState();
            const toggled = computeToggledSettings(
              current.activeSettings,
              current.lastActivePresetId,
            );
            const state = store.setActiveSettings(toggled);
            return { state, tabStatus: buildUnsupportedStatus(state.activeSettings) };
          }
          case 'CYCLE_QUICK_PRESET': {
            const current = store.loadState();
            const cycled = computeNextQuickPreset(current.activeSettings);
            const state = store.setActiveSettings(cycled);
            return { state, tabStatus: buildUnsupportedStatus(state.activeSettings) };
          }
          case 'REMEMBER_FOR_VIDEO': {
            const state = store.rememberVideoSettings(
              message.videoKey,
              message.settings,
              message.title,
            );
            return { state, tabStatus: buildUnsupportedStatus(state.activeSettings) };
          }
          case 'FORGET_FOR_VIDEO': {
            const state = store.forgetVideoSettings(message.videoKey);
            return { state, tabStatus: buildUnsupportedStatus(state.activeSettings) };
          }
          case 'SAVE_CUSTOM_PRESET': {
            return { state: store.saveCustomPreset(message.preset) };
          }
          case 'DELETE_CUSTOM_PRESET': {
            return { state: store.deleteCustomPreset(message.id) };
          }
          case 'IMPORT_CUSTOM_PRESETS': {
            return store.importCustomPresets(message.rawJson);
          }
          case 'RESOLVE_VIDEO_SETTINGS': {
            return store.resolveSettingsForVideo(message.videoKey);
          }
          case 'ACTIVATE_OPTIONAL_SITE':
          case 'SYNC_OPTIONAL_SITES': {
            const state = store.loadState();
            return { state, tabStatus: buildUnsupportedStatus(state.activeSettings) };
          }
          case 'OPEN_LOCAL_STUDIO': {
            return { ok: true };
          }
        }
      } catch (error) {
        return {
          error:
            error instanceof Error ? error.message : 'Falha ao ler presets locais.',
        };
      }
    },
  };
}
