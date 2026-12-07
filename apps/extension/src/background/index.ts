import type { BackgroundMessage, ContentMessage } from '../shared/messages.js';
import { createBackgroundController } from './router.js';
import { ExtensionStorageRepository } from './storage.js';

const repository = new ExtensionStorageRepository(chrome.storage.local);

const controller = createBackgroundController({
  repository,
  async getActiveTab() {
    const tabs = await chrome.tabs.query({ active: true, currentWindow: true });
    const tab = tabs[0];
    if (!tab) {
      return null;
    }
    return { id: tab.id, url: tab.url };
  },
  async sendToTab<T>(tabId: number, message: ContentMessage): Promise<T | null> {
    try {
      const response = (await chrome.tabs.sendMessage(tabId, message)) as T | undefined;
      return response ?? null;
    } catch {
      return null;
    }
  },
  async openLocalStudio() {
    const url = chrome.runtime.getURL('src/local-studio/index.html');
    await chrome.tabs.create({ url });
  },
});

chrome.runtime.onMessage.addListener(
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

chrome.commands.onCommand.addListener((command) => {
  void controller.handleCommand(command);
});
