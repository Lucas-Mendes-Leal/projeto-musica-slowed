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
  executeScript(
    injection:
      | {
          readonly target: { readonly tabId: number };
          readonly files: readonly string[];
        }
      | {
          readonly target: { readonly tabId: number };
          readonly world?: 'ISOLATED' | 'MAIN';
          // eslint-disable-next-line @typescript-eslint/no-explicit-any
          readonly func: (...args: any[]) => unknown;
          readonly args?: readonly unknown[];
        },
  ): Promise<unknown>;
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

export interface WebExtensionTabCaptureApi {
  getMediaStreamId(
    options: { readonly targetTabId?: number; readonly consumerTabId?: number },
    callback?: (streamId: string) => void,
  ): Promise<string> | void;
}

export interface WebExtensionOffscreenApi {
  createDocument(parameters: {
    readonly url: string;
    readonly reasons: readonly string[];
    readonly justification: string;
  }): Promise<void>;
  closeDocument(): Promise<void>;
  hasDocument?(): Promise<boolean>;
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
    readonly onRemoved?: {
      addListener(callback: (tabId: number) => void): void;
    };
    readonly onUpdated?: {
      addListener(
        callback: (
          tabId: number,
          changeInfo: { readonly url?: string; readonly status?: string },
          tab: ExtensionTabInfo,
        ) => void,
      ): void;
    };
  };
  readonly runtime: {
    readonly lastError?: {
      readonly message?: string;
    };
    getURL(path: string): string;
    getManifest?(): {
      readonly content_scripts?: ReadonlyArray<{
        readonly js?: readonly string[];
      }>;
    };
    getContexts?(filter: {
      readonly contextTypes?: readonly string[];
      readonly documentUrls?: readonly string[];
    }): Promise<
      ReadonlyArray<{
        readonly contextType?: string;
        readonly documentUrl?: string;
      }>
    >;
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
  readonly tabCapture?: WebExtensionTabCaptureApi;
  readonly offscreen?: WebExtensionOffscreenApi;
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

export function isTabCaptureSupported(
  api: Pick<WebExtensionApiLike, 'tabCapture' | 'offscreen'> | undefined,
): boolean {
  return Boolean(
    api?.tabCapture &&
      typeof api.tabCapture.getMediaStreamId === 'function' &&
      api?.offscreen &&
      typeof api.offscreen.createDocument === 'function',
  );
}

export function requestTabCaptureMediaStreamId(
  api: Pick<WebExtensionApiLike, 'tabCapture' | 'runtime'>,
  tabId: number,
): Promise<string> {
  const tabCapture = api.tabCapture;
  if (!tabCapture || typeof tabCapture.getMediaStreamId !== 'function') {
    return Promise.reject(
      new Error('Captura de áudio da aba (tabCapture) indisponível neste navegador.'),
    );
  }

  return new Promise<string>((resolve, reject) => {
    let settled = false;

    const finishSuccess = (streamId: string | undefined) => {
      if (settled) return;
      settled = true;
      if (typeof streamId === 'string' && streamId.trim().length > 0) {
        resolve(streamId);
      } else {
        reject(new Error('O navegador não forneceu o stream de áudio desta aba.'));
      }
    };

    const finishError = (err: unknown) => {
      if (settled) return;
      settled = true;
      reject(
        err instanceof Error
          ? err
          : new Error(typeof err === 'string' ? err : 'Falha ao capturar áudio da aba.'),
      );
    };

    try {
      const maybePromise = tabCapture.getMediaStreamId(
        { targetTabId: tabId },
        (streamId: string) => {
          const lastErrorMessage = api.runtime.lastError?.message;
          if (lastErrorMessage) {
            finishError(new Error(lastErrorMessage));
            return;
          }
          finishSuccess(streamId);
        },
      );

      if (
        maybePromise &&
        typeof (maybePromise as Promise<string>).then === 'function'
      ) {
        (maybePromise as Promise<string>).then(finishSuccess, finishError);
      }
    } catch (error) {
      finishError(error);
    }
  });
}
