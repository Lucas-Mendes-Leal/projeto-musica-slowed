import type {
  BackgroundMessage,
  BackgroundResponse,
  ErrorResponse,
  StateAndTabResponse,
  StateOnlyResponse,
} from '../shared/messages';

export interface PopupBridge {
  send(message: BackgroundMessage): Promise<BackgroundResponse>;
}

export const chromePopupBridge: PopupBridge = {
  async send(message: BackgroundMessage): Promise<BackgroundResponse> {
    return (await chrome.runtime.sendMessage(message)) as BackgroundResponse;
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
