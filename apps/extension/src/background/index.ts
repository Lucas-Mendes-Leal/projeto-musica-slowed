import {
  getPresetById,
  type AudioSettings,
} from '@slowcore/audio-presets';
import { computeGraphParameters } from '../audio/audioGraph.js';
import {
  applyCompatMediaRateInPage,
  type CompatRateCommand,
  type CompatRateResult,
} from '../compat/mediaRateHook.js';
import type {
  BackgroundMessage,
  ContentMessage,
  OffscreenMessage,
  OffscreenResponse,
  OffscreenStatusResponse,
} from '../shared/messages.js';
import {
  canUseTabCaptureOnUrl,
  filterOptionalGrantedOrigins,
} from '../shared/siteSupport.js';
import {
  getWebExtensionApi,
  isTabCaptureSupported,
  registerCommandListener,
  requestTabCaptureMediaStreamId,
} from '../shared/webExtensionApi.js';
import {
  createBackgroundController,
  type BackgroundTabCaptureAdapter,
  type CompatRateStatus,
  type TabCaptureSessionStatus,
} from './router.js';
import { ExtensionStorageRepository } from './storage.js';

const OPTIONAL_CONTENT_SCRIPT_ID = 'slowcore-optional-sites';
const OFFSCREEN_DOCUMENT_PATH = 'src/offscreen/index.html';

const extApi = getWebExtensionApi();
const repository = new ExtensionStorageRepository(extApi.storage.local);

let creatingOffscreenPromise: Promise<void> | null = null;
let capturedTabId: number | null = null;
let capturedTabOrigin: string | null = null;

function safeUrlOrigin(rawUrl: string | undefined): string | null {
  if (!rawUrl) {
    return null;
  }
  try {
    return new URL(rawUrl).origin;
  } catch {
    return null;
  }
}

function getBuiltContentScriptFiles(): string[] {
  const manifest = extApi.runtime.getManifest?.();
  const files = manifest?.content_scripts?.[0]?.js ?? [];
  return files.filter((item) => typeof item === 'string' && item.trim().length > 0);
}

async function hasOriginPermission(origins: readonly string[]): Promise<boolean> {
  if (!extApi.permissions || origins.length === 0) {
    return false;
  }
  try {
    return await extApi.permissions.contains({ origins });
  } catch {
    return false;
  }
}

async function ensureContentScriptInjected(tabId: number): Promise<boolean> {
  if (!extApi.scripting?.executeScript) {
    return false;
  }
  const files = getBuiltContentScriptFiles();
  if (files.length === 0) {
    return false;
  }
  try {
    await extApi.scripting.executeScript({
      target: { tabId },
      files,
    });
    return true;
  } catch {
    return false;
  }
}

async function syncOptionalSiteScripts(): Promise<void> {
  if (!extApi.permissions?.getAll || !extApi.scripting?.registerContentScripts) {
    return;
  }
  const files = getBuiltContentScriptFiles();
  if (files.length === 0) {
    return;
  }
  try {
    const granted = await extApi.permissions.getAll();
    const matches = filterOptionalGrantedOrigins(granted.origins);
    await extApi.scripting
      .unregisterContentScripts?.({ ids: [OPTIONAL_CONTENT_SCRIPT_ID] })
      .catch(() => undefined);

    if (matches.length > 0) {
      await extApi.scripting.registerContentScripts([
        {
          id: OPTIONAL_CONTENT_SCRIPT_ID,
          matches,
          js: files,
          runAt: 'document_idle',
          persistAcrossSessions: true,
        },
      ]);
    }
  } catch {
    // Ignora falha silenciosa em navegadores sem suporte dinamico completo
  }
}

async function hasOffscreenDocument(): Promise<boolean> {
  const offscreenUrl = extApi.runtime.getURL(OFFSCREEN_DOCUMENT_PATH);
  if (typeof extApi.runtime.getContexts === 'function') {
    try {
      const contexts = await extApi.runtime.getContexts({
        contextTypes: ['OFFSCREEN_DOCUMENT'],
        documentUrls: [offscreenUrl],
      });
      if (contexts.length > 0) {
        return true;
      }
    } catch {
      // Fallback para hasDocument caso getContexts nao exista
    }
  }
  if (typeof extApi.offscreen?.hasDocument === 'function') {
    try {
      return await extApi.offscreen.hasDocument();
    } catch {
      return false;
    }
  }
  return false;
}

async function ensureOffscreenDocument(): Promise<void> {
  if (!extApi.offscreen?.createDocument) {
    throw new Error('Documento offscreen indisponível neste navegador.');
  }
  if (await hasOffscreenDocument()) {
    return;
  }
  if (!creatingOffscreenPromise) {
    creatingOffscreenPromise = extApi.offscreen
      .createDocument({
        url: OFFSCREEN_DOCUMENT_PATH,
        reasons: ['USER_MEDIA'],
        justification:
          'Processar e reproduzir áudio da aba via Web Audio API no Modo Compatibilidade.',
      })
      .finally(() => {
        creatingOffscreenPromise = null;
      });
  }
  await creatingOffscreenPromise;
}

async function closeOffscreenDocumentIfExists(): Promise<void> {
  if (!extApi.offscreen?.closeDocument) {
    return;
  }
  try {
    if (await hasOffscreenDocument()) {
      await extApi.offscreen.closeDocument();
    }
  } catch {
    // Ignora erro caso o documento ja tenha sido encerrado
  }
}

async function sendToOffscreen(
  message: OffscreenMessage,
): Promise<OffscreenStatusResponse> {
  const response = (await extApi.runtime.sendMessage(
    message,
  )) as OffscreenResponse | undefined;
  if (!response) {
    throw new Error('O motor de áudio em segundo plano não respondeu.');
  }
  if ('error' in response && typeof response.error === 'string') {
    throw new Error(response.error);
  }
  return response as OffscreenStatusResponse;
}

async function executeCompatRateHook(
  tabId: number,
  command: CompatRateCommand,
): Promise<CompatRateStatus> {
  if (!extApi.scripting?.executeScript) {
    return { speedControlActive: false, trackedMediaCount: 0 };
  }
  const rawResults = (await extApi.scripting.executeScript({
    target: { tabId },
    world: 'MAIN',
    func: applyCompatMediaRateInPage,
    args: [command],
  })) as Array<{ readonly result?: CompatRateResult }> | undefined;

  const firstResult = Array.isArray(rawResults) ? rawResults[0]?.result : undefined;
  return {
    speedControlActive: Boolean(firstResult?.speedControlActive),
    trackedMediaCount:
      typeof firstResult?.trackedMediaCount === 'number'
        ? firstResult.trackedMediaCount
        : 0,
  };
}

function defaultInactiveCaptureStatus(): TabCaptureSessionStatus {
  return {
    active: false,
    tabId: null,
    audioContextState: 'uninitialized',
    settings: getPresetById('normal').settings,
  };
}

const tabCaptureAdapter: BackgroundTabCaptureAdapter = {
  isAvailable() {
    return isTabCaptureSupported(extApi);
  },

  async getStatus() {
    if (!isTabCaptureSupported(extApi)) {
      return defaultInactiveCaptureStatus();
    }
    if (!(await hasOffscreenDocument())) {
      capturedTabId = null;
      capturedTabOrigin = null;
      return defaultInactiveCaptureStatus();
    }
    try {
      const status = await sendToOffscreen({
        target: 'offscreen',
        type: 'OFFSCREEN_GET_STATUS',
      });
      if (!status.active) {
        capturedTabId = null;
        capturedTabOrigin = null;
      } else {
        capturedTabId = status.tabId;
      }
      return status;
    } catch {
      return defaultInactiveCaptureStatus();
    }
  },

  async startCapture(tabId, settings, providedStreamId) {
    if (!isTabCaptureSupported(extApi)) {
      throw new Error(
        'Modo Compatibilidade (Captura de Aba) indisponível neste navegador.',
      );
    }

    const streamId =
      typeof providedStreamId === 'string' && providedStreamId.trim().length > 0
        ? providedStreamId
        : await requestTabCaptureMediaStreamId(extApi, tabId);

    await ensureOffscreenDocument();
    const status = await sendToOffscreen({
      target: 'offscreen',
      type: 'OFFSCREEN_START_CAPTURE',
      tabId,
      streamId,
      settings,
    });

    capturedTabId = tabId;
    try {
      const tabs = await extApi.tabs.query({ active: true, currentWindow: true });
      const matched = tabs.find((t) => t.id === tabId);
      capturedTabOrigin = safeUrlOrigin(matched?.url);
    } catch {
      capturedTabOrigin = null;
    }

    return status;
  },

  async applySettings(settings) {
    if (!isTabCaptureSupported(extApi) || !(await hasOffscreenDocument())) {
      return defaultInactiveCaptureStatus();
    }
    return await sendToOffscreen({
      target: 'offscreen',
      type: 'OFFSCREEN_APPLY_SETTINGS',
      settings,
    });
  },

  async stopCapture() {
    capturedTabId = null;
    capturedTabOrigin = null;
    if (await hasOffscreenDocument()) {
      await sendToOffscreen({
        target: 'offscreen',
        type: 'OFFSCREEN_STOP_CAPTURE',
      }).catch(() => undefined);
      await closeOffscreenDocumentIfExists();
    }
  },

  async applyCompatMediaRate(tabId, settings) {
    const params = computeGraphParameters(settings);
    return await executeCompatRateHook(tabId, {
      action: 'apply',
      active: !params.isBypassed,
      playbackRate: params.playbackRate,
      preservePitch: params.preservePitch,
    });
  },

  async getCompatMediaRateStatus(tabId) {
    return await executeCompatRateHook(tabId, { action: 'status' });
  },

  async releaseCompatMediaRate(tabId) {
    await executeCompatRateHook(tabId, { action: 'release' }).catch(
      () => undefined,
    );
  },
};

const controller = createBackgroundController({
  repository,
  async getActiveTab() {
    const tabs = await extApi.tabs.query({ active: true, currentWindow: true });
    const tab = tabs[0];
    if (!tab) {
      return null;
    }
    return { id: tab.id, url: tab.url };
  },
  async sendToTab<T>(tabId: number, message: ContentMessage): Promise<T | null> {
    try {
      const response = (await extApi.tabs.sendMessage(tabId, message)) as T | undefined;
      return response ?? null;
    } catch {
      return null;
    }
  },
  async openLocalStudio() {
    const url = extApi.runtime.getURL('src/local-studio/index.html');
    await extApi.tabs.create({ url });
  },
  hasOriginPermission,
  ensureContentScriptInjected,
  syncOptionalSiteScripts,
  tabCapture: tabCaptureAdapter,
});

extApi.runtime.onMessage.addListener(
  (rawMessage: unknown, sender, sendResponse) => {
    if (
      !rawMessage ||
      typeof rawMessage !== 'object' ||
      (rawMessage as { target?: unknown }).target === 'offscreen'
    ) {
      return false;
    }

    const message = rawMessage as BackgroundMessage;
    void controller
      .handleMessage(message, sender.tab?.id)
      .then((response) => sendResponse(response))
      .catch((error: unknown) => {
        sendResponse({
          error: error instanceof Error ? error.message : 'Falha interna na extensão.',
        });
      });
    return true;
  },
);

extApi.tabs.onRemoved?.addListener((removedTabId) => {
  void (async () => {
    const activeTabId =
      capturedTabId ?? (await tabCaptureAdapter.getStatus()).tabId;
    if (activeTabId === removedTabId) {
      await tabCaptureAdapter.stopCapture();
    }
  })();
});

extApi.tabs.onUpdated?.addListener((updatedTabId, changeInfo, tab) => {
  const nextUrl = changeInfo.url;
  if (!nextUrl) {
    return;
  }

  void (async () => {
    const activeTabId =
      capturedTabId ?? (await tabCaptureAdapter.getStatus()).tabId;
    if (activeTabId !== updatedTabId) {
      return;
    }

    const nextOrigin = safeUrlOrigin(nextUrl ?? tab.url);
    if (
      capturedTabOrigin !== null &&
      nextOrigin === capturedTabOrigin &&
      canUseTabCaptureOnUrl(nextUrl)
    ) {
      return;
    }

    await tabCaptureAdapter.stopCapture();
    await tabCaptureAdapter.releaseCompatMediaRate(updatedTabId);
  })();
});

registerCommandListener(extApi, (command) => {
  void controller.handleCommand(command);
});

void syncOptionalSiteScripts();
