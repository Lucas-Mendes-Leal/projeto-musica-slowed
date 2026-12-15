import type { AudioSettings } from '@slowcore/audio-presets';
import {
  canUseTabCaptureOnUrl,
  detectBuiltInPlatform,
  detectDrmRestrictedSite,
  formatTabCaptureServiceLabel,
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
  type TabCaptureInfo,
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

export interface TabCaptureSessionStatus {
  readonly active: boolean;
  readonly tabId: number | null;
  readonly audioContextState: AudioContextState | 'uninitialized';
  readonly settings: AudioSettings;
}

export interface CompatRateStatus {
  readonly speedControlActive: boolean;
  readonly trackedMediaCount: number;
}

export interface BackgroundTabCaptureAdapter {
  isAvailable(): boolean;
  getStatus(): Promise<TabCaptureSessionStatus>;
  startCapture(
    tabId: number,
    settings: AudioSettings,
    providedStreamId?: string,
  ): Promise<TabCaptureSessionStatus>;
  applySettings(settings: AudioSettings): Promise<TabCaptureSessionStatus>;
  stopCapture(): Promise<void>;
  applyCompatMediaRate(
    tabId: number,
    settings: AudioSettings,
  ): Promise<CompatRateStatus>;
  getCompatMediaRateStatus(tabId: number): Promise<CompatRateStatus>;
  releaseCompatMediaRate(tabId: number): Promise<void>;
}

export interface BackgroundControllerDeps {
  readonly repository: ExtensionStorageRepository;
  getActiveTab(): Promise<ActiveTabInfo | null>;
  sendToTab<T>(tabId: number, message: ContentMessage): Promise<T | null>;
  openLocalStudio?(): Promise<void> | void;
  hasOriginPermission?(origins: readonly string[]): Promise<boolean>;
  ensureContentScriptInjected?(tabId: number): Promise<boolean>;
  syncOptionalSiteScripts?(): Promise<void>;
  readonly tabCapture?: BackgroundTabCaptureAdapter;
}

interface UnsupportedStatusExtras {
  readonly tabUrl?: string | null;
  readonly drmRestricted?: DrmRestrictedInfo | null;
  readonly optionalSite?: OptionalSiteStatus | null;
  readonly tabCapture?: TabCaptureInfo | null;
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
    ...(extras.tabCapture !== undefined ? { tabCapture: extras.tabCapture } : {}),
  };
}

function buildActiveTabCaptureMediaStatus(options: {
  readonly tabId: number;
  readonly tabUrl: string | null;
  readonly captureStatus: TabCaptureSessionStatus;
  readonly rateStatus: CompatRateStatus;
  readonly fallbackSettings: AudioSettings;
}): TabMediaStatus {
  const serviceLabel = formatTabCaptureServiceLabel(options.tabUrl ?? undefined);
  const drmRestricted =
    options.tabUrl !== null ? detectDrmRestrictedSite(options.tabUrl) : null;

  return {
    supported: true,
    platform: 'tab-capture',
    videoKey: null,
    trackTitle: serviceLabel,
    hasVideoElement: options.rateStatus.trackedMediaCount > 0,
    adPlaying: false,
    audioContextState: options.captureStatus.audioContextState,
    rememberedForVideo: false,
    settings: options.captureStatus.settings ?? options.fallbackSettings,
    tabUrl: options.tabUrl,
    drmRestricted,
    optionalSite: null,
    tabCapture: {
      active: true,
      available: true,
      tabId: options.tabId,
      speedControlActive: options.rateStatus.speedControlActive,
      trackedMediaCount: options.rateStatus.trackedMediaCount,
      serviceLabel,
    },
  };
}

/** Depois de reinjetar o script na página: quantas vezes perguntar de novo e a pausa entre elas. */
const STATUS_RETRY_ATTEMPTS = 8;
const STATUS_RETRY_DELAY_MS = 150;

export function createBackgroundController(deps: BackgroundControllerDeps) {
  function buildIdleTabCaptureInfo(
    tabUrl: string | undefined,
  ): TabCaptureInfo | undefined {
    if (!deps.tabCapture) {
      return undefined;
    }
    const available = deps.tabCapture.isAvailable() && canUseTabCaptureOnUrl(tabUrl);
    return {
      active: false,
      available,
      tabId: null,
      speedControlActive: false,
      trackedMediaCount: 0,
      serviceLabel: formatTabCaptureServiceLabel(tabUrl),
    };
  }

  /**
   * Pergunta à página o estado do vídeo. Se ninguém responde, a página foi aberta antes de a
   * extensão ser atualizada ou recarregada (o script antigo fica "órfão") ou o site é opcional
   * e acabou de ser liberado: injeta o script de novo e pergunta outra vez, sem pedir F5.
   */
  async function requestTabStatus(tabId: number): Promise<TabMediaStatus | null> {
    const status = await deps.sendToTab<TabMediaStatus>(tabId, { type: 'GET_TAB_STATUS' });
    if (status || !deps.ensureContentScriptInjected) {
      return status;
    }
    const injected = await deps.ensureContentScriptInjected(tabId);
    if (!injected) {
      return null;
    }
    // o script injetado carrega o resto em segundo plano: espera ele começar a responder
    for (let attempt = 0; attempt < STATUS_RETRY_ATTEMPTS; attempt += 1) {
      const retried = await deps.sendToTab<TabMediaStatus>(tabId, { type: 'GET_TAB_STATUS' });
      if (retried) {
        return retried;
      }
      await new Promise((resolve) => setTimeout(resolve, STATUS_RETRY_DELAY_MS));
    }
    return null;
  }

  async function inspectSupportedActiveTab(state: ExtensionStorageState): Promise<{
    tabId: number | null;
    tabStatus: TabMediaStatus;
  }> {
    const activeTab = await deps.getActiveTab();
    if (!activeTab || activeTab.id === undefined) {
      return {
        tabId: null,
        tabStatus: createUnsupportedTabStatus(state.activeSettings, {
          tabCapture: deps.tabCapture
            ? {
                active: false,
                available: false,
                tabId: null,
                speedControlActive: false,
                trackedMediaCount: 0,
                serviceLabel: null,
              }
            : undefined,
        }),
      };
    }

    const tabUrl = activeTab.url;

    if (deps.tabCapture && deps.tabCapture.isAvailable()) {
      const captureStatus = await deps.tabCapture.getStatus();
      if (captureStatus.active && captureStatus.tabId === activeTab.id) {
        let rateStatus: CompatRateStatus = {
          speedControlActive: false,
          trackedMediaCount: 0,
        };
        try {
          rateStatus = await deps.tabCapture.getCompatMediaRateStatus(activeTab.id);
        } catch {
          // Falha ao consultar velocidade na pagina nao interrompe captura da aba
        }
        return {
          tabId: activeTab.id,
          tabStatus: buildActiveTabCaptureMediaStatus({
            tabId: activeTab.id,
            tabUrl: tabUrl ?? null,
            captureStatus,
            rateStatus,
            fallbackSettings: state.activeSettings,
          }),
        };
      }
    }

    const idleTabCapture = buildIdleTabCaptureInfo(tabUrl);

    if (tabUrl !== undefined) {
      const drmRestricted = detectDrmRestrictedSite(tabUrl);
      if (drmRestricted !== null) {
        return {
          tabId: null,
          tabStatus: createUnsupportedTabStatus(state.activeSettings, {
            tabUrl,
            drmRestricted,
            tabCapture: idleTabCapture,
          }),
        };
      }

      const builtinPlatform = detectBuiltInPlatform(tabUrl);
      if (builtinPlatform === null) {
        const permissionReq = getSitePermissionRequest(tabUrl);
        if (permissionReq === null) {
          return {
            tabId: null,
            tabStatus: createUnsupportedTabStatus(state.activeSettings, {
              tabUrl,
              tabCapture: idleTabCapture,
            }),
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
              tabCapture: idleTabCapture,
            }),
          };
        }

        const status = await requestTabStatus(activeTab.id);

        if (!status || !status.supported) {
          return {
            tabId: null,
            tabStatus: createUnsupportedTabStatus(state.activeSettings, {
              tabUrl,
              optionalSite,
              tabCapture: idleTabCapture,
            }),
          };
        }

        return {
          tabId: activeTab.id,
          tabStatus: {
            ...status,
            tabUrl,
            optionalSite,
            ...(idleTabCapture !== undefined ? { tabCapture: idleTabCapture } : {}),
          },
        };
      }
    }

    const status = await requestTabStatus(activeTab.id);

    if (!status || !status.supported) {
      return {
        tabId: null,
        tabStatus: createUnsupportedTabStatus(state.activeSettings, {
          tabUrl: tabUrl ?? null,
          tabCapture: idleTabCapture,
        }),
      };
    }

    return {
      tabId: activeTab.id,
      tabStatus: {
        ...status,
        tabUrl: tabUrl ?? null,
        ...(idleTabCapture !== undefined ? { tabCapture: idleTabCapture } : {}),
      },
    };
  }

  async function updateCapturedTabSettings(
    tabId: number,
    tabStatus: TabMediaStatus,
    nextSettings: AudioSettings,
  ): Promise<TabMediaStatus> {
    if (!deps.tabCapture) {
      return { ...tabStatus, settings: nextSettings };
    }
    const captureStatus = await deps.tabCapture.applySettings(nextSettings);
    let rateStatus: CompatRateStatus = {
      speedControlActive: tabStatus.tabCapture?.speedControlActive ?? false,
      trackedMediaCount: tabStatus.tabCapture?.trackedMediaCount ?? 0,
    };
    try {
      rateStatus = await deps.tabCapture.applyCompatMediaRate(tabId, nextSettings);
    } catch {
      // Reverb/EQ no offscreen seguem ativos mesmo se executeScript falhar
    }
    return buildActiveTabCaptureMediaStatus({
      tabId,
      tabUrl: tabStatus.tabUrl ?? null,
      captureStatus,
      rateStatus,
      fallbackSettings: nextSettings,
    });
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
        ? computeToggledSettings(
            currentSettings,
            initialState.lastActivePresetId,
            initialState.lastActiveAmbienceId ?? null,
            initialState.lastActiveSecondAmbienceId ?? null,
          )
        : computeNextQuickPreset(currentSettings);

    const nextCustomId =
      nextSettings.presetId === 'custom'
        ? initialState.activeCustomPresetId ?? null
        : null;
    let nextState = await deps.repository.setActiveSettings(
      nextSettings,
      nextCustomId,
    );

    if (tabStatus.platform === 'tab-capture' && deps.tabCapture) {
      const updatedStatus = await updateCapturedTabSettings(
        tabId,
        tabStatus,
        nextSettings,
      );
      return {
        state: nextState,
        tabStatus: updatedStatus,
      };
    }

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

  /**
   * Fase 10: repassa "Repetir música" / "Repetir trecho" à aba ativa. Com "Lembrar música"
   * ligado, a repetição é guardada junto. Captura de aba (modo Compatibilidade) não tem vídeo
   * para controlar e fica de fora.
   */
  async function applyLoopToActiveTab(
    contentMessage: Extract<ContentMessage, { type: 'SET_LOOP' | 'MARK_LOOP_POINT' }>,
  ): Promise<{ state: ExtensionStorageState; tabStatus: TabMediaStatus }> {
    let state = await deps.repository.loadState();
    const { tabId, tabStatus } = await inspectSupportedActiveTab(state);
    if (tabId === null || !tabStatus.supported || tabStatus.platform === 'tab-capture') {
      return { state, tabStatus };
    }

    const updatedStatus = await deps.sendToTab<TabMediaStatus>(tabId, contentMessage);
    if (!updatedStatus) {
      return { state, tabStatus };
    }
    if (updatedStatus.rememberedForVideo && updatedStatus.videoKey && updatedStatus.loop) {
      state = await deps.repository.rememberVideoLoop(updatedStatus.videoKey, updatedStatus.loop);
    }
    return {
      state,
      tabStatus: {
        ...updatedStatus,
        tabUrl: tabStatus.tabUrl ?? null,
        ...(tabStatus.optionalSite !== undefined ? { optionalSite: tabStatus.optionalSite } : {}),
        ...(tabStatus.tabCapture !== undefined ? { tabCapture: tabStatus.tabCapture } : {}),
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
            if (tabStatus.platform === 'tab-capture' && deps.tabCapture) {
              const updatedStatus = await updateCapturedTabSettings(
                tabId,
                tabStatus,
                state.activeSettings,
              );
              return { state, tabStatus: updatedStatus };
            }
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
          const nextSettings = computeToggledSettings(
            state.activeSettings,
            state.lastActivePresetId,
            state.lastActiveAmbienceId ?? null,
            state.lastActiveSecondAmbienceId ?? null,
          );
          const nextState = await deps.repository.setActiveSettings(
            nextSettings,
            nextSettings.presetId === 'custom'
              ? state.activeCustomPresetId ?? null
              : null,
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
            null,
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
            undefined,
            message.loop,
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

        case 'REMEMBER_LOOP_FOR_VIDEO': {
          const state = await deps.repository.rememberVideoLoop(message.videoKey, message.loop);
          return { state };
        }

        case 'SET_TAB_LOOP':
        case 'MARK_TAB_LOOP_POINT': {
          return await applyLoopToActiveTab(
            message.type === 'SET_TAB_LOOP'
              ? { type: 'SET_LOOP', loop: message.loop }
              : { type: 'MARK_LOOP_POINT', point: message.point },
          );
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

        case 'START_TAB_CAPTURE': {
          if (!deps.tabCapture || !deps.tabCapture.isAvailable()) {
            return {
              error:
                'Modo Compatibilidade (Captura de Aba) indisponível neste navegador. Use Chrome ou Edge no computador.',
            };
          }

          const activeTab = await deps.getActiveTab();
          const targetTabId = message.tabId ?? activeTab?.id;
          const targetUrl =
            activeTab && activeTab.id === targetTabId ? activeTab.url : undefined;

          if (targetTabId === undefined || !canUseTabCaptureOnUrl(targetUrl)) {
            return {
              error:
                'Não é possível capturar áudio desta aba (use uma página http/https normal fora das lojas e páginas internas).',
            };
          }

          const prevCapture = await deps.tabCapture.getStatus();
          if (
            prevCapture.active &&
            prevCapture.tabId !== null &&
            prevCapture.tabId !== targetTabId
          ) {
            await deps.tabCapture
              .releaseCompatMediaRate(prevCapture.tabId)
              .catch(() => undefined);
          }

          let state = await deps.repository.loadState();
          let targetSettings = state.activeSettings;
          if (!targetSettings.enabled || targetSettings.presetId === 'normal') {
            targetSettings = computeToggledSettings(
              targetSettings,
              state.lastActivePresetId,
              state.lastActiveAmbienceId ?? null,
              state.lastActiveSecondAmbienceId ?? null,
            );
            state = await deps.repository.setActiveSettings(
              targetSettings,
              targetSettings.presetId === 'custom'
                ? state.activeCustomPresetId ?? null
                : null,
            );
          }

          const captureStatus = await deps.tabCapture.startCapture(
            targetTabId,
            targetSettings,
            message.streamId,
          );

          let rateStatus: CompatRateStatus = {
            speedControlActive: false,
            trackedMediaCount: 0,
          };
          try {
            rateStatus = await deps.tabCapture.applyCompatMediaRate(
              targetTabId,
              targetSettings,
            );
          } catch {
            // Reverb e EQ continuam ativos mesmo se a pagina bloquear executeScript
          }

          return {
            state,
            tabStatus: buildActiveTabCaptureMediaStatus({
              tabId: targetTabId,
              tabUrl: targetUrl ?? null,
              captureStatus,
              rateStatus,
              fallbackSettings: targetSettings,
            }),
          };
        }

        case 'STOP_TAB_CAPTURE': {
          if (deps.tabCapture) {
            const prev = await deps.tabCapture.getStatus();
            await deps.tabCapture.stopCapture().catch(() => undefined);
            if (prev.tabId !== null) {
              await deps.tabCapture
                .releaseCompatMediaRate(prev.tabId)
                .catch(() => undefined);
            }
          }
          const state = await deps.repository.loadState();
          const { tabStatus } = await inspectSupportedActiveTab(state);
          return { state, tabStatus };
        }

        case 'TAB_CAPTURE_ENDED': {
          if (deps.tabCapture) {
            const current = await deps.tabCapture.getStatus();
            if (!current.active || current.tabId === message.tabId) {
              await deps.tabCapture.stopCapture().catch(() => undefined);
            }
            await deps.tabCapture
              .releaseCompatMediaRate(message.tabId)
              .catch(() => undefined);
          }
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
