import type { OffscreenMessage, OffscreenResponse } from '../shared/messages.js';
import { getWebExtensionApi } from '../shared/webExtensionApi.js';
import { OffscreenCaptureController } from './captureController.js';

const extApi = getWebExtensionApi();

const captureController = new OffscreenCaptureController({
  onCaptureEnded(tabId) {
    void Promise.resolve(
      extApi.runtime.sendMessage({
        type: 'TAB_CAPTURE_ENDED',
        tabId,
      }),
    ).catch(() => undefined);
  },
});

async function handleOffscreenMessage(
  message: OffscreenMessage,
): Promise<OffscreenResponse> {
  switch (message.type) {
    case 'OFFSCREEN_START_CAPTURE':
      return await captureController.startCapture(
        message.tabId,
        message.streamId,
        message.settings,
      );
    case 'OFFSCREEN_APPLY_SETTINGS':
      return captureController.applySettings(message.settings);
    case 'OFFSCREEN_STOP_CAPTURE':
      return await captureController.stopCapture();
    case 'OFFSCREEN_GET_STATUS':
      return captureController.getStatus();
  }
}

extApi.runtime.onMessage.addListener((rawMessage, _sender, sendResponse) => {
  if (
    !rawMessage ||
    typeof rawMessage !== 'object' ||
    (rawMessage as { target?: unknown }).target !== 'offscreen'
  ) {
    return false;
  }

  void handleOffscreenMessage(rawMessage as OffscreenMessage)
    .then((response) => sendResponse(response))
    .catch((error: unknown) => {
      sendResponse({
        error:
          error instanceof Error
            ? error.message
            : 'Falha ao processar captura de áudio na aba.',
      });
    });

  return true;
});
