import { describe, expect, it, vi } from 'vitest';
import {
  getWebExtensionApi,
  registerCommandListener,
  type WebExtensionApiLike,
} from '../../src/shared/webExtensionApi.js';

function createStubApi(withCommands: boolean): WebExtensionApiLike {
  return {
    storage: {
      local: {
        get: vi.fn(async () => ({})),
        set: vi.fn(async () => undefined),
      },
    },
    tabs: {
      query: vi.fn(async () => []),
      sendMessage: vi.fn(async () => undefined as never),
      create: vi.fn(async () => undefined),
    },
    runtime: {
      getURL: vi.fn((path: string) => `ext://${path}`),
      sendMessage: vi.fn(async () => undefined as never),
      onMessage: {
        addListener: vi.fn(),
      },
    },
    ...(withCommands
      ? {
          commands: {
            onCommand: {
              addListener: vi.fn(),
            },
          },
        }
      : {}),
  };
}

describe('webExtensionApi', () => {
  it('prioriza browser (Firefox) sobre chrome (Chromium) e falha claramente sem nenhum dos dois', () => {
    const firefoxApi = createStubApi(false);
    const chromeApi = createStubApi(true);

    expect(getWebExtensionApi({ browser: firefoxApi, chrome: chromeApi })).toBe(
      firefoxApi,
    );
    expect(getWebExtensionApi({ chrome: chromeApi })).toBe(chromeApi);
    expect(() => getWebExtensionApi({})).toThrow(/browser\/chrome/i);
  });

  it('registra atalhos quando disponiveis e ignora sem erro no Firefox Android (sem commands)', () => {
    const firefoxAndroidApi = createStubApi(false);
    const onCommand = vi.fn();
    expect(registerCommandListener(firefoxAndroidApi, onCommand)).toBe(false);

    const desktopApi = createStubApi(true);
    expect(registerCommandListener(desktopApi, onCommand)).toBe(true);
    expect(desktopApi.commands?.onCommand?.addListener).toHaveBeenCalledWith(
      onCommand,
    );
  });
});
