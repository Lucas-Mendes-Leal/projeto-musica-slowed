import { createLocalStoragePopupBridge } from '../android/androidStorage';
import type {
  BackgroundMessage,
  BackgroundResponse,
  ErrorResponse,
  StateAndTabResponse,
  StateOnlyResponse,
} from '../shared/messages';
import { filterOptionalGrantedOrigins } from '../shared/siteSupport';
import {
  getWebExtensionApi,
  requestTabCaptureMediaStreamId,
  type WebExtensionGlobalScope,
} from '../shared/webExtensionApi';

export interface PopupBridge {
  send(message: BackgroundMessage): Promise<BackgroundResponse>;
  openLocalStudio?(): void;
  requestSitePermission?(origins: readonly string[]): Promise<boolean>;
  removeSitePermission?(origins: readonly string[]): Promise<boolean>;
  getGrantedOptionalOrigins?(): Promise<string[]>;
  requestTabCapture?(): Promise<{ readonly tabId: number; readonly streamId: string }>;
}

export function hasWebExtensionRuntime(
  scope: WebExtensionGlobalScope = globalThis as unknown as WebExtensionGlobalScope,
): boolean {
  const candidate = scope.browser ?? scope.chrome;
  return Boolean(
    candidate?.runtime && typeof candidate.runtime.sendMessage === 'function',
  );
}

export const chromePopupBridge: PopupBridge = {
  async send(message: BackgroundMessage): Promise<BackgroundResponse> {
    return (await getWebExtensionApi().runtime.sendMessage(message)) as BackgroundResponse;
  },
  openLocalStudio(): void {
    const extApi = getWebExtensionApi();
    const url = extApi.runtime.getURL('src/local-studio/index.html');
    void extApi.tabs.create({ url });
  },
  async requestSitePermission(origins: readonly string[]): Promise<boolean> {
    const extApi = getWebExtensionApi();
    if (!extApi.permissions?.request) {
      return false;
    }
    return extApi.permissions.request({ origins });
  },
  async removeSitePermission(origins: readonly string[]): Promise<boolean> {
    const extApi = getWebExtensionApi();
    if (!extApi.permissions?.remove) {
      return false;
    }
    return extApi.permissions.remove({ origins });
  },
  async getGrantedOptionalOrigins(): Promise<string[]> {
    const extApi = getWebExtensionApi();
    if (!extApi.permissions?.getAll) {
      return [];
    }
    const all = await extApi.permissions.getAll();
    return filterOptionalGrantedOrigins(all.origins);
  },
  async requestTabCapture(): Promise<{
    readonly tabId: number;
    readonly streamId: string;
  }> {
    const extApi = getWebExtensionApi();
    const tabs = await extApi.tabs.query({ active: true, currentWindow: true });
    const tabId = tabs[0]?.id;
    if (tabId === undefined) {
      throw new Error('Nenhuma aba ativa encontrada para capturar o áudio.');
    }
    const streamId = await requestTabCaptureMediaStreamId(extApi, tabId);
    return { tabId, streamId };
  },
};

export function createRuntimePopupBridge(): PopupBridge {
  return hasWebExtensionRuntime()
    ? chromePopupBridge
    : createLocalStoragePopupBridge();
}

export function isErrorResponse(
  response: BackgroundResponse,
): response is ErrorResponse {
  return 'error' in response && typeof response.error === 'string';
}

export function isStateAndTabResponse(
  response: BackgroundResponse,
): response is StateAndTabResponse {
  return 'state' in response && 'tabStatus' in response;
}

export function isStateOnlyResponse(
  response: BackgroundResponse,
): response is StateOnlyResponse {
  return 'state' in response && !('tabStatus' in response);
}
