import {
  clampAudioSettings,
  getPresetById,
  isPresetId,
  parsePresetJson,
  type AudioSettings,
  type CustomPreset,
  type PresetId,
} from '@slowcore/audio-presets';
import {
  computeNextQuickPreset,
  computeToggledSettings,
  MAX_REMEMBERED_VIDEOS,
  mergeSettingsPatch,
  normalizeCustomPresetInput,
  prunePerVideoSettings,
  resolveLastActive,
  resolveNextActiveCustomPresetId,
  sanitizeCustomPresetRecord,
  sanitizeLastActiveAmbienceId,
} from '../background/storage.js';
import type { PopupBridge } from '../popup/api.js';
import { getAndroidBridge, type SlowCoreAndroidBridge } from './androidBridge.js';
import { loopForStorage, type LoopState } from '../shared/loopRange.js';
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

/**
 * Sincronia da lista de presets salvos entre WebViews do app Android.
 * Cada aba (Arquivo Local, YouTube, Web) roda em uma origem diferente e tem
 * seu proprio localStorage; a lista compartilhada fica no app nativo.
 */
export interface SharedCustomPresetSync {
  /** JSON de array de presets, ou null quando o app ainda nao guardou nada. */
  load(): string | null;
  save(json: string): boolean;
}

export function createBridgeCustomPresetSync(
  bridge: SlowCoreAndroidBridge | null = getAndroidBridge(),
): SharedCustomPresetSync | null {
  if (
    !bridge ||
    typeof bridge.loadCustomPresetsJson !== 'function' ||
    typeof bridge.saveCustomPresetsJson !== 'function'
  ) {
    return null;
  }
  return {
    load() {
      try {
        const raw = bridge.loadCustomPresetsJson!();
        return typeof raw === 'string' && raw.trim().length > 0 ? raw : null;
      } catch {
        return null;
      }
    },
    save(json) {
      try {
        return bridge.saveCustomPresetsJson!(json) === true;
      } catch {
        return false;
      }
    },
  };
}

function parseSharedCustomPresets(raw: string): CustomPreset[] | null {
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return null;
    const presets: CustomPreset[] = [];
    for (const item of parsed) {
      const sanitized = sanitizeCustomPresetRecord(item);
      if (sanitized) presets.push(sanitized);
    }
    return presets;
  } catch {
    return null;
  }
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
    lastActiveAmbienceId: null,
    lastActiveSecondAmbienceId: null,
    activeCustomPresetId: null,
    perVideoSettings: {},
    customPresets: [],
    rateOnlyMode: false,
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
  const lastActiveAmbienceId = sanitizeLastActiveAmbienceId(rawState.lastActiveAmbienceId);
  const lastActiveSecondAmbienceId = sanitizeLastActiveAmbienceId(
    rawState.lastActiveSecondAmbienceId,
  );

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
        ...withLoop(loopForStorage(value.loop)),
      };
    }
  }

  const customPresets: CustomPreset[] = [];
  if (Array.isArray(rawState.customPresets)) {
    for (const item of rawState.customPresets) {
      const sanitized = sanitizeCustomPresetRecord(item);
      if (sanitized) customPresets.push(sanitized);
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

function withLoop(loop: LoopState | undefined): { loop?: LoopState } {
  return loop !== undefined ? { loop } : {};
}

export class AndroidLocalStorageStore {
  private readonly storage: KeyValueStorageLike;
  private readonly maxRememberedVideos: number;
  private readonly sharedPresets: SharedCustomPresetSync | null;
  private lastSharedPresetsJson: string | null = null;

  constructor(
    storage: KeyValueStorageLike = getDefaultStorage(),
    maxRememberedVideos: number = MAX_REMEMBERED_VIDEOS,
    sharedPresets: SharedCustomPresetSync | null = createBridgeCustomPresetSync(),
  ) {
    this.storage = storage;
    this.maxRememberedVideos = maxRememberedVideos;
    this.sharedPresets = sharedPresets;
  }

  loadState(): AndroidStorageState {
    const localState = this.loadLocalState();
    return this.mergeSharedCustomPresets(localState);
  }

  private loadLocalState(): AndroidStorageState {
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

  /**
   * Usa a lista compartilhada do app quando existir; se o app ainda nao tiver
   * nenhuma (primeira execucao apos atualizar), envia a lista local para la.
   */
  private mergeSharedCustomPresets(state: AndroidStorageState): AndroidStorageState {
    if (!this.sharedPresets) {
      return state;
    }
    const raw = this.sharedPresets.load();
    if (raw === null) {
      if (state.customPresets.length > 0) {
        this.pushSharedCustomPresets(state.customPresets);
      }
      return state;
    }
    const shared = parseSharedCustomPresets(raw);
    if (shared === null) {
      return state;
    }
    this.lastSharedPresetsJson = JSON.stringify(shared);
    return {
      ...state,
      customPresets: shared,
      activeCustomPresetId: resolveNextActiveCustomPresetId(
        state.activeSettings,
        shared,
        state.activeCustomPresetId ?? null,
        null,
      ),
    };
  }

  private pushSharedCustomPresets(presets: readonly CustomPreset[]): void {
    if (!this.sharedPresets) return;
    const json = JSON.stringify(presets);
    if (json === this.lastSharedPresetsJson) return;
    if (this.sharedPresets.save(json)) {
      this.lastSharedPresetsJson = json;
    }
  }

  private saveState(state: AndroidStorageState): AndroidStorageState {
    const activeSettings = clampAudioSettings(state.activeSettings);
    const cleanState: AndroidStorageState = {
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
      rateOnlyMode: Boolean(state.rateOnlyMode),
    };
    this.storage.setItem(ANDROID_STORAGE_KEY, JSON.stringify(cleanState));
    this.pushSharedCustomPresets(cleanState.customPresets);
    return cleanState;
  }

  setActiveSettings(
    settings: Partial<AudioSettings>,
    requestedCustomPresetId?: string | null,
  ): AndroidStorageState {
    const state = this.loadState();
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
    loop?: LoopState,
  ): AndroidStorageState {
    const trimmedKey = videoKey.trim();
    if (!trimmedKey) {
      throw new Error('videoKey inválido para salvar preferência por música.');
    }

    const state = this.loadState();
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
  rememberVideoLoop(videoKey: string, loop: LoopState): AndroidStorageState {
    const trimmedKey = videoKey.trim();
    const state = this.loadState();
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
          ...withLoop(entry.loop),
        };
      }
    }

    return {
      settings: clampAudioSettings(state.activeSettings),
      rememberedForVideo: false,
    };
  }

  saveCustomPreset(preset: CustomPreset): AndroidStorageState {
    const normalized = normalizeCustomPresetInput(preset);
    const state = this.loadState();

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
      activeCustomPresetId:
        state.activeCustomPresetId === trimmed ? null : state.activeCustomPresetId,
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
      const normalized = normalizeCustomPresetInput(incoming);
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
            const state = store.setActiveSettings(
              message.settings,
              message.activeCustomPresetId,
            );
            return { state, tabStatus: buildUnsupportedStatus(state.activeSettings) };
          }
          case 'TOGGLE_ACTIVE_TAB': {
            const current = store.loadState();
            const toggled = computeToggledSettings(
              current.activeSettings,
              current.lastActivePresetId,
              current.lastActiveAmbienceId ?? null,
              current.lastActiveSecondAmbienceId ?? null,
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
              undefined,
              message.loop,
            );
            return { state, tabStatus: buildUnsupportedStatus(state.activeSettings) };
          }
          case 'REMEMBER_LOOP_FOR_VIDEO': {
            return { state: store.rememberVideoLoop(message.videoKey, message.loop) };
          }
          case 'SET_TAB_LOOP':
          case 'MARK_TAB_LOOP_POINT': {
            // sem aba de vídeo aqui: repetir é controlado pela gaveta da própria página
            const state = store.loadState();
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
          case 'START_TAB_CAPTURE': {
            return {
              error:
                'Modo Compatibilidade (Captura de Aba) indisponível neste navegador. Use Chrome ou Edge no computador.',
            };
          }
          case 'STOP_TAB_CAPTURE': {
            const state = store.loadState();
            return { state, tabStatus: buildUnsupportedStatus(state.activeSettings) };
          }
          case 'TAB_CAPTURE_ENDED': {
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
