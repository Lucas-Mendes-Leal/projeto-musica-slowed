import type { BackgroundMessage, ContentMessage } from '../shared/messages.js';
import {
  getWebExtensionApi,
  registerCommandListener,
} from '../shared/webExtensionApi.js';
import { createBackgroundController } from './router.js';
import { ExtensionStorageRepository } from './storage.js';

const extApi = getWebExtensionApi();
const repository = new ExtensionStorageRepository(extApi.storage.local);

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
