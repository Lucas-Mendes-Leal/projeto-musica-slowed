import type {
  BackgroundMessage,
  BackgroundResponse,
  ErrorResponse,
  StateAndTabResponse,
  StateOnlyResponse,
} from '../shared/messages';

export interface PopupBridge {
  send(message: BackgroundMessage): Promise<BackgroundResponse>;
  openLocalStudio?(): void;
}

export const chromePopupBridge: PopupBridge = {
  async send(message: BackgroundMessage): Promise<BackgroundResponse> {
    return (await chrome.runtime.sendMessage(message)) as BackgroundResponse;
  },
  openLocalStudio(): void {
    const url = chrome.runtime.getURL('src/local-studio/index.html');
    void chrome.tabs.create({ url });
  },
};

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
