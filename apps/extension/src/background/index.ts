import type { BackgroundMessage, ContentMessage } from '../shared/messages.js';
import { filterOptionalGrantedOrigins } from '../shared/siteSupport.js';
import {
  getWebExtensionApi,
  registerCommandListener,
} from '../shared/webExtensionApi.js';
import { createBackgroundController } from './router.js';
import { ExtensionStorageRepository } from './storage.js';

const OPTIONAL_CONTENT_SCRIPT_ID = 'slowcore-optional-sites';
const extApi = getWebExtensionApi();
const repository = new ExtensionStorageRepository(extApi.storage.local);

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
});

extApi.runtime.onMessage.addListener(
  (message: BackgroundMessage, sender, sendResponse) => {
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

registerCommandListener(extApi, (command) => {
  void controller.handleCommand(command);
});

void syncOptionalSiteScripts();
