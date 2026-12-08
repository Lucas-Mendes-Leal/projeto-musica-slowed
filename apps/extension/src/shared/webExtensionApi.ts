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

export interface WebExtensionPermissionsApi {
  contains(permissions: { readonly origins?: readonly string[] }): Promise<boolean>;
  request(permissions: { readonly origins: readonly string[] }): Promise<boolean>;
  remove(permissions: { readonly origins: readonly string[] }): Promise<boolean>;
  getAll(): Promise<{
    readonly origins?: string[];
    readonly permissions?: string[];
  }>;
}

export interface WebExtensionScriptingApi {
  executeScript(injection: {
    readonly target: { readonly tabId: number };
    readonly files: readonly string[];
  }): Promise<unknown>;
  registerContentScripts?(
    scripts: ReadonlyArray<{
      readonly id: string;
      readonly matches: readonly string[];
      readonly js: readonly string[];
      readonly runAt?: 'document_start' | 'document_end' | 'document_idle';
      readonly persistAcrossSessions?: boolean;
    }>,
  ): Promise<void>;
  unregisterContentScripts?(filter?: { readonly ids?: readonly string[] }): Promise<void>;
  getRegisteredContentScripts?(
    filter?: { readonly ids?: readonly string[] },
  ): Promise<ReadonlyArray<{ readonly id: string }>>;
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
    getManifest?(): {
      readonly content_scripts?: ReadonlyArray<{
        readonly js?: readonly string[];
      }>;
    };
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
  readonly permissions?: WebExtensionPermissionsApi;
  readonly scripting?: WebExtensionScriptingApi;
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
