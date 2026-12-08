import type { AudioSettings } from '@slowcore/audio-presets';
import {
  detectBuiltInPlatform,
  detectDrmRestrictedSite,
  getSitePermissionRequest,
  type DrmRestrictedInfo,
} from '../shared/siteSupport.js';
import {
  COMMAND_CYCLE_QUICK_PRESET,
  COMMAND_TOGGLE_EFFECT,
  type BackgroundMessage,
  type BackgroundResponse,
  type ContentMessage,
  type ExtensionStorageState,
  type OptionalSiteStatus,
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
  hasOriginPermission?(origins: readonly string[]): Promise<boolean>;
  ensureContentScriptInjected?(tabId: number): Promise<boolean>;
  syncOptionalSiteScripts?(): Promise<void>;
}

interface UnsupportedStatusExtras {
  readonly tabUrl?: string | null;
  readonly drmRestricted?: DrmRestrictedInfo | null;
  readonly optionalSite?: OptionalSiteStatus | null;
}

function createUnsupportedTabStatus(
  settings: AudioSettings,
  extras: UnsupportedStatusExtras = {},
): TabMediaStatus {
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
    tabUrl: extras.tabUrl ?? null,
    drmRestricted: extras.drmRestricted ?? null,
    optionalSite: extras.optionalSite ?? null,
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

    const tabUrl = activeTab.url;
    if (tabUrl !== undefined) {
      const drmRestricted = detectDrmRestrictedSite(tabUrl);
      if (drmRestricted !== null) {
        return {
          tabId: null,
          tabStatus: createUnsupportedTabStatus(state.activeSettings, {
            tabUrl,
            drmRestricted,
          }),
        };
      }

      const builtinPlatform = detectBuiltInPlatform(tabUrl);
      if (builtinPlatform === null) {
        const permissionReq = getSitePermissionRequest(tabUrl);
        if (permissionReq === null) {
          return {
            tabId: null,
            tabStatus: createUnsupportedTabStatus(state.activeSettings, { tabUrl }),
          };
        }

        const granted = deps.hasOriginPermission
          ? await deps.hasOriginPermission(permissionReq.origins)
          : false;
        const optionalSite: OptionalSiteStatus = {
          ...permissionReq,
          granted,
        };

        if (!granted) {
          return {
            tabId: null,
            tabStatus: createUnsupportedTabStatus(state.activeSettings, {
              tabUrl,
              optionalSite,
            }),
          };
        }

        let status = await deps.sendToTab<TabMediaStatus>(activeTab.id, {
          type: 'GET_TAB_STATUS',
        });
        if (!status && deps.ensureContentScriptInjected) {
          const injected = await deps.ensureContentScriptInjected(activeTab.id);
          if (injected) {
            status = await deps.sendToTab<TabMediaStatus>(activeTab.id, {
              type: 'GET_TAB_STATUS',
            });
          }
        }

        if (!status || !status.supported) {
          return {
            tabId: null,
            tabStatus: createUnsupportedTabStatus(state.activeSettings, {
              tabUrl,
              optionalSite,
            }),
          };
        }

        return {
          tabId: activeTab.id,
          tabStatus: {
            ...status,
            tabUrl,
            optionalSite,
          },
        };
      }
    }

    const status = await deps.sendToTab<TabMediaStatus>(activeTab.id, {
      type: 'GET_TAB_STATUS',
    });

    if (!status || !status.supported) {
      return {
        tabId: null,
        tabStatus: createUnsupportedTabStatus(state.activeSettings, {
          tabUrl: tabUrl ?? null,
        }),
      };
    }

    return {
      tabId: activeTab.id,
      tabStatus: {
        ...status,
        tabUrl: tabUrl ?? null,
      },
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
          const state = await deps.repository.setActiveSettings(
            message.settings,
            message.activeCustomPresetId,
          );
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

        case 'ACTIVATE_OPTIONAL_SITE': {
          await deps.syncOptionalSiteScripts?.();
          const activeTab = await deps.getActiveTab();
          if (activeTab?.id !== undefined && deps.ensureContentScriptInjected) {
            await deps.ensureContentScriptInjected(activeTab.id);
          }
          const state = await deps.repository.loadState();
          const { tabStatus } = await inspectSupportedActiveTab(state);
          return { state, tabStatus };
        }

        case 'SYNC_OPTIONAL_SITES': {
          await deps.syncOptionalSiteScripts?.();
          const state = await deps.repository.loadState();
          const { tabStatus } = await inspectSupportedActiveTab(state);
          return { state, tabStatus };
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
