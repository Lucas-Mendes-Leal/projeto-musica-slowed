import type { AudioSettings } from '@slowcore/audio-presets';
import { detectSupportedPlatform } from '../content/youtubeObserver.js';
import {
  COMMAND_CYCLE_QUICK_PRESET,
  COMMAND_TOGGLE_EFFECT,
  type BackgroundMessage,
  type BackgroundResponse,
  type ContentMessage,
  type ExtensionStorageState,
  type TabMediaStatus,
} from '../shared/messages.js';
import {
  ExtensionStorageRepository,
  computeNextQuickPreset,
  computeToggledSettings,
} from './storage.js';

export interface ActiveTabInfo {
  readonly id?: number;
  readonly url?: string;
}

export interface BackgroundControllerDeps {
  readonly repository: ExtensionStorageRepository;
  getActiveTab(): Promise<ActiveTabInfo | null>;
  sendToTab<T>(tabId: number, message: ContentMessage): Promise<T | null>;
  openLocalStudio?(): Promise<void> | void;
}

function createUnsupportedTabStatus(settings: AudioSettings): TabMediaStatus {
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

export function createBackgroundController(deps: BackgroundControllerDeps) {
  async function inspectSupportedActiveTab(state: ExtensionStorageState): Promise<{
    tabId: number | null;
    tabStatus: TabMediaStatus;
  }> {
    const activeTab = await deps.getActiveTab();
    if (!activeTab || activeTab.id === undefined) {
      return {
        tabId: null,
        tabStatus: createUnsupportedTabStatus(state.activeSettings),
      };
    }

    if (activeTab.url !== undefined && detectSupportedPlatform(activeTab.url) === null) {
      return {
        tabId: null,
        tabStatus: createUnsupportedTabStatus(state.activeSettings),
      };
    }

    const status = await deps.sendToTab<TabMediaStatus>(activeTab.id, {
      type: 'GET_TAB_STATUS',
    });

    if (!status || !status.supported) {
      return {
        tabId: null,
        tabStatus: createUnsupportedTabStatus(state.activeSettings),
      };
    }

    return {
      tabId: activeTab.id,
      tabStatus: status,
    };
  }

  async function applyModeToActiveTab(
    mode: 'toggle' | 'cycle',
  ): Promise<{ state: ExtensionStorageState; tabStatus: TabMediaStatus } | null> {
    const initialState = await deps.repository.loadState();
    const { tabId, tabStatus } = await inspectSupportedActiveTab(initialState);

    if (tabId === null || !tabStatus.supported) {
      return null;
    }

    const currentSettings = tabStatus.settings ?? initialState.activeSettings;
    const nextSettings =
      mode === 'toggle'
        ? computeToggledSettings(currentSettings, initialState.lastActivePresetId)
        : computeNextQuickPreset(currentSettings);

    let nextState = await deps.repository.setActiveSettings(nextSettings);

    if (tabStatus.rememberedForVideo && tabStatus.videoKey) {
      nextState = await deps.repository.rememberVideoSettings(
        tabStatus.videoKey,
        nextSettings,
        tabStatus.trackTitle ?? undefined,
      );
    }

    const updatedStatus = await deps.sendToTab<TabMediaStatus>(tabId, {
      type: 'APPLY_SETTINGS',
      settings: nextSettings,
      rememberedForVideo: tabStatus.rememberedForVideo,
    });

    return {
      state: nextState,
      tabStatus: updatedStatus ?? {
        ...tabStatus,
        settings: nextSettings,
      },
    };
  }

  async function handleCommand(command: string): Promise<AudioSettings | null> {
    if (command === COMMAND_TOGGLE_EFFECT) {
      const result = await applyModeToActiveTab('toggle');
      return result ? result.tabStatus.settings : null;
    }
    if (command === COMMAND_CYCLE_QUICK_PRESET) {
      const result = await applyModeToActiveTab('cycle');
      return result ? result.tabStatus.settings : null;
    }
    return null;
  }

  async function handleMessage(
    message: BackgroundMessage,
    senderTabId?: number,
  ): Promise<BackgroundResponse> {
    try {
      switch (message.type) {
        case 'GET_STATE': {
          const state = await deps.repository.loadState();
          const { tabStatus } = await inspectSupportedActiveTab(state);
          return { state, tabStatus };
        }

        case 'SET_GLOBAL_SETTINGS': {
          const state = await deps.repository.setActiveSettings(message.settings);
          const { tabId, tabStatus } = await inspectSupportedActiveTab(state);
          if (tabId !== null) {
            const updatedStatus = await deps.sendToTab<TabMediaStatus>(tabId, {
              type: 'APPLY_SETTINGS',
              settings: state.activeSettings,
              rememberedForVideo: false,
            });
            return {
              state,
              tabStatus: updatedStatus ?? {
                ...tabStatus,
                settings: state.activeSettings,
                rememberedForVideo: false,
              },
            };
          }
          return { state, tabStatus };
        }

        case 'TOGGLE_ACTIVE_TAB': {
          const result = await applyModeToActiveTab('toggle');
          if (result) {
            return result;
          }
          const state = await deps.repository.loadState();
          const nextState = await deps.repository.setActiveSettings(
            computeToggledSettings(state.activeSettings, state.lastActivePresetId),
          );
          return {
            state: nextState,
            tabStatus: createUnsupportedTabStatus(nextState.activeSettings),
          };
        }

        case 'CYCLE_QUICK_PRESET': {
          const result = await applyModeToActiveTab('cycle');
          if (result) {
            return result;
          }
          const state = await deps.repository.loadState();
          const nextState = await deps.repository.setActiveSettings(
            computeNextQuickPreset(state.activeSettings),
          );
          return {
            state: nextState,
            tabStatus: createUnsupportedTabStatus(nextState.activeSettings),
          };
        }

        case 'REMEMBER_FOR_VIDEO': {
          const state = await deps.repository.rememberVideoSettings(
            message.videoKey,
            message.settings,
            message.title,
          );
          const savedEntry = state.perVideoSettings[message.videoKey];
          const appliedSettings = savedEntry
            ? savedEntry.settings
            : state.activeSettings;

          const { tabId, tabStatus } = await inspectSupportedActiveTab(state);
          const targetTabId = tabId ?? senderTabId ?? null;
          if (targetTabId !== null && tabStatus.videoKey === message.videoKey) {
            const updatedStatus = await deps.sendToTab<TabMediaStatus>(targetTabId, {
              type: 'APPLY_SETTINGS',
              settings: appliedSettings,
              rememberedForVideo: true,
            });
            return {
              state,
              tabStatus: updatedStatus ?? {
                ...tabStatus,
                settings: appliedSettings,
                rememberedForVideo: true,
              },
            };
          }
          return { state, tabStatus };
        }

        case 'FORGET_FOR_VIDEO': {
          const state = await deps.repository.forgetVideoSettings(message.videoKey);
          const { tabId, tabStatus } = await inspectSupportedActiveTab(state);
          if (tabId !== null && tabStatus.videoKey === message.videoKey) {
            const updatedStatus = await deps.sendToTab<TabMediaStatus>(tabId, {
              type: 'APPLY_SETTINGS',
              settings: state.activeSettings,
              rememberedForVideo: false,
            });
            return {
              state,
              tabStatus: updatedStatus ?? {
                ...tabStatus,
                settings: state.activeSettings,
                rememberedForVideo: false,
              },
            };
          }
          return { state, tabStatus };
        }

        case 'SAVE_CUSTOM_PRESET': {
          const state = await deps.repository.saveCustomPreset(message.preset);
          return { state };
        }

        case 'DELETE_CUSTOM_PRESET': {
          const state = await deps.repository.deleteCustomPreset(message.id);
          return { state };
        }

        case 'IMPORT_CUSTOM_PRESETS': {
          return await deps.repository.importCustomPresets(message.rawJson);
        }

        case 'RESOLVE_VIDEO_SETTINGS': {
          return await deps.repository.resolveSettingsForVideo(message.videoKey);
        }

        case 'OPEN_LOCAL_STUDIO': {
          await deps.openLocalStudio?.();
          return { ok: true };
        }
      }
    } catch (error) {
      return {
        error:
          error instanceof Error ? error.message : 'Erro desconhecido no serviço.',
      };
    }
  }

  return {
    handleCommand,
    handleMessage,
  };
}
