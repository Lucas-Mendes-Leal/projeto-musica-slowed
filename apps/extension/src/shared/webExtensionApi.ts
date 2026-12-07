import type { StorageAreaLike } from '../background/storage.js';

export interface ExtensionTabInfo {
  readonly id?: number;
  readonly url?: string;
}

export interface MessageSenderInfo {
  readonly tab?: {
    readonly id?: number;
  };
}

export interface WebExtensionApiLike {
  readonly storage: {
    readonly local: StorageAreaLike;
  };
  readonly tabs: {
    query(queryInfo: {
      readonly active?: boolean;
      readonly currentWindow?: boolean;
    }): Promise<ExtensionTabInfo[]>;
    sendMessage<T = unknown>(tabId: number, message: unknown): Promise<T>;
    create(createProperties: { readonly url: string }): Promise<unknown>;
  };
  readonly runtime: {
    getURL(path: string): string;
    sendMessage<T = unknown>(message: unknown): Promise<T>;
    readonly onMessage: {
      addListener<M = unknown>(
        callback: (
          message: M,
          sender: MessageSenderInfo,
          sendResponse: (response?: unknown) => void,
        ) => boolean | void,
      ): void;
    };
  };
  readonly commands?: {
    readonly onCommand?: {
      addListener(callback: (command: string) => void): void;
    };
  };
}

export interface WebExtensionGlobalScope {
  readonly browser?: WebExtensionApiLike;
  readonly chrome?: WebExtensionApiLike;
}

export function getWebExtensionApi(
  scope: WebExtensionGlobalScope = globalThis as unknown as WebExtensionGlobalScope,
): WebExtensionApiLike {
  const api = scope.browser ?? scope.chrome;
  if (!api) {
    throw new Error(
      'API WebExtensions (browser/chrome) indisponível neste contexto.',
    );
  }
  return api;
}

export function registerCommandListener(
  api: Pick<WebExtensionApiLike, 'commands'>,
  handler: (command: string) => void,
): boolean {
  if (!api.commands?.onCommand) {
    return false;
  }
  api.commands.onCommand.addListener(handler);
  return true;
}
