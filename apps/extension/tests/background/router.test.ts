import { describe, expect, it, vi } from 'vitest';
import { getPresetById } from '@slowcore/audio-presets';
import { createBackgroundController } from '../../src/background/router.js';
import {
  ExtensionStorageRepository,
  type StorageAreaLike,
} from '../../src/background/storage.js';
import {
  COMMAND_CYCLE_QUICK_PRESET,
  COMMAND_TOGGLE_EFFECT,
  type ContentMessage,
  type StateAndTabResponse,
  type TabMediaStatus,
} from '../../src/shared/messages.js';

function createMemoryStorage(): StorageAreaLike {
  let store: Record<string, unknown> = {};
  return {
    async get(keys) {
      if (typeof keys === 'string') {
        return keys in store ? { [keys]: store[keys] } : {};
      }
      return { ...store };
    },
    async set(items) {
      store = { ...store, ...items };
    },
  };
}

function createFakeTabChannel(initialStatus: TabMediaStatus) {
  let tabStatus = initialStatus;
  const spy = vi.fn(
    async (_tabId: number, message: ContentMessage): Promise<TabMediaStatus | null> => {
      if (message.type === 'GET_TAB_STATUS') {
        return tabStatus;
      }
      if (message.type === 'APPLY_SETTINGS') {
        tabStatus = {
          ...tabStatus,
          settings: message.settings,
          rememberedForVideo:
            message.rememberedForVideo ?? tabStatus.rememberedForVideo,
        };
        return tabStatus;
      }
      return null;
    },
  );

  return {
    spy,
    sendToTab: <T>(tabId: number, message: ContentMessage) =>
      spy(tabId, message) as Promise<T | null>,
  };
}

describe('background router', () => {
  it('executa comandos de atalho apenas em abas YouTube/YT Music e atualiza musica lembrada', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    let activeTab: { id?: number; url?: string } | null = {
      id: 10,
      url: 'https://www.google.com/',
    };

    const channel = createFakeTabChannel({
      supported: true,
      platform: 'youtube',
      videoKey: 'youtube:dQw4w9WgXcQ',
      trackTitle: 'Faixa Teste',
      hasVideoElement: true,
      adPlaying: false,
      audioContextState: 'running',
      rememberedForVideo: true,
      settings: getPresetById('slowed-reverb').settings,
    });

    await repository.rememberVideoSettings(
      'youtube:dQw4w9WgXcQ',
      getPresetById('slowed-reverb').settings,
      'Faixa Teste',
    );

    const controller = createBackgroundController({
      repository,
      getActiveTab: async () => activeTab,
      sendToTab: channel.sendToTab,
    });

    // Aba nao suportada ignora comando
    expect(await controller.handleCommand(COMMAND_TOGGLE_EFFECT)).toBeNull();
    expect(channel.spy).not.toHaveBeenCalled();

    // Aba YouTube Music responde ao comando toggle-effect e atualiza video lembrado
    activeTab = { id: 42, url: 'https://music.youtube.com/watch?v=dQw4w9WgXcQ' };
    const afterToggle = await controller.handleCommand(COMMAND_TOGGLE_EFFECT);
    expect(afterToggle?.enabled).toBe(false);
    expect(afterToggle?.presetId).toBe('slowed-reverb');

    const rememberedAfterToggle = await repository.resolveSettingsForVideo(
      'youtube:dQw4w9WgXcQ',
    );
    expect(rememberedAfterToggle.settings.enabled).toBe(false);

    // Atalho rapido alterna para slowed-reverb e depois nightcore
    const cycle1 = await controller.handleCommand(COMMAND_CYCLE_QUICK_PRESET);
    expect(cycle1?.presetId).toBe('slowed-reverb');
    expect(cycle1?.enabled).toBe(true);

    const cycle2 = await controller.handleCommand(COMMAND_CYCLE_QUICK_PRESET);
    expect(cycle2?.presetId).toBe('nightcore');
    expect(cycle2?.enabled).toBe(true);
  });

  it('roteia mensagens do popup e do content script corretamente', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    const channel = createFakeTabChannel({
      supported: true,
      platform: 'youtube',
      videoKey: 'youtube:abc123',
      trackTitle: 'Musica Legal',
      hasVideoElement: true,
      adPlaying: false,
      audioContextState: 'uninitialized',
      rememberedForVideo: false,
      settings: getPresetById('normal').settings,
    });

    const controller = createBackgroundController({
      repository,
      getActiveTab: async () => ({
        id: 7,
        url: 'https://www.youtube.com/watch?v=abc123',
      }),
      sendToTab: channel.sendToTab,
    });

    const initial = (await controller.handleMessage({
      type: 'GET_STATE',
    })) as StateAndTabResponse;
    expect(initial.tabStatus.videoKey).toBe('youtube:abc123');

    const afterGlobal = (await controller.handleMessage({
      type: 'SET_GLOBAL_SETTINGS',
      settings: getPresetById('nightcore').settings,
    })) as StateAndTabResponse;
    expect(afterGlobal.state.activeSettings.presetId).toBe('nightcore');
    expect(afterGlobal.tabStatus.settings.presetId).toBe('nightcore');

    const afterRemember = (await controller.handleMessage({
      type: 'REMEMBER_FOR_VIDEO',
      videoKey: 'youtube:abc123',
      settings: getPresetById('ultra-slowed').settings,
      title: 'Musica Legal',
    })) as StateAndTabResponse;
    expect(afterRemember.tabStatus.rememberedForVideo).toBe(true);
    expect(afterRemember.tabStatus.settings.presetId).toBe('ultra-slowed');

    const resolved = await controller.handleMessage({
      type: 'RESOLVE_VIDEO_SETTINGS',
      videoKey: 'youtube:abc123',
    });
    expect(resolved).toMatchObject({
      rememberedForVideo: true,
      settings: { presetId: 'ultra-slowed' },
    });

    const afterForget = (await controller.handleMessage({
      type: 'FORGET_FOR_VIDEO',
      videoKey: 'youtube:abc123',
    })) as StateAndTabResponse;
    expect(afterForget.tabStatus.rememberedForVideo).toBe(false);
    expect(afterForget.tabStatus.settings.presetId).toBe('nightcore');
  });

  it('suporta m.youtube.com em comandos e abre Aba Arquivo Local por OPEN_LOCAL_STUDIO', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    const channel = createFakeTabChannel({
      supported: true,
      platform: 'youtube-mobile',
      videoKey: 'youtube:mob777',
      trackTitle: 'Mobile Track',
      hasVideoElement: true,
      adPlaying: false,
      audioContextState: 'running',
      rememberedForVideo: false,
      settings: getPresetById('normal').settings,
    });
    const openLocalStudio = vi.fn(async () => undefined);

    const controller = createBackgroundController({
      repository,
      getActiveTab: async () => ({
        id: 99,
        url: 'https://m.youtube.com/watch?v=mob777',
      }),
      sendToTab: channel.sendToTab,
      openLocalStudio,
    });

    const cycled = await controller.handleCommand(COMMAND_CYCLE_QUICK_PRESET);
    expect(cycled?.presetId).toBe('slowed-reverb');
    expect(channel.spy).toHaveBeenCalledWith(99, {
      type: 'APPLY_SETTINGS',
      settings: getPresetById('slowed-reverb').settings,
      rememberedForVideo: false,
    });

    const openRes = await controller.handleMessage({ type: 'OPEN_LOCAL_STUDIO' });
    expect(openRes).toEqual({ ok: true });
    expect(openLocalStudio).toHaveBeenCalledTimes(1);
  });

  it('bloqueia sites com DRM, informa site opcional pendente e injeta script apos autorizacao', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    let currentUrl = 'https://open.spotify.com/track/xyz';
    let permissionGranted = false;
    let injected = false;

    const sendToTabSpy = vi.fn(
      async (_tabId: number, message: ContentMessage): Promise<TabMediaStatus | null> => {
        if (!injected) {
          return null;
        }
        if (message.type === 'GET_TAB_STATUS') {
          return {
            supported: true,
            platform: 'soundcloud',
            videoKey: 'soundcloud:artista/track',
            trackTitle: 'Track SC',
            hasVideoElement: true,
            adPlaying: false,
            audioContextState: 'running',
            rememberedForVideo: false,
            settings: getPresetById('normal').settings,
          };
        }
        return null;
      },
    );
    const ensureContentScriptInjected = vi.fn(async () => {
      injected = true;
      return true;
    });
    const syncOptionalSiteScripts = vi.fn(async () => undefined);

    const controller = createBackgroundController({
      repository,
      getActiveTab: async () => ({ id: 55, url: currentUrl }),
      sendToTab: <T>(tabId: number, message: ContentMessage) =>
        sendToTabSpy(tabId, message) as Promise<T | null>,
      hasOriginPermission: async () => permissionGranted,
      ensureContentScriptInjected,
      syncOptionalSiteScripts,
    });

    // 1. Site com DRM nunca sofre injecao nem recebimento de mensagem
    const spotifyState = (await controller.handleMessage({
      type: 'GET_STATE',
    })) as StateAndTabResponse;
    expect(spotifyState.tabStatus.supported).toBe(false);
    expect(spotifyState.tabStatus.drmRestricted?.serviceName).toBe('Spotify Web');
    expect(sendToTabSpy).not.toHaveBeenCalled();

    // 2. SoundCloud sem permissao pede autorizacao sem injetar
    currentUrl = 'https://soundcloud.com/artista/track';
    const scPending = (await controller.handleMessage({
      type: 'GET_STATE',
    })) as StateAndTabResponse;
    expect(scPending.tabStatus.supported).toBe(false);
    expect(scPending.tabStatus.optionalSite).toMatchObject({
      label: 'SoundCloud',
      platformHint: 'soundcloud',
      granted: false,
    });
    expect(ensureContentScriptInjected).not.toHaveBeenCalled();

    // 3. Usuario autoriza -> ACTIVATE_OPTIONAL_SITE sincroniza, injeta e conecta
    permissionGranted = true;
    const scActive = (await controller.handleMessage({
      type: 'ACTIVATE_OPTIONAL_SITE',
      origins: ['https://soundcloud.com/*', 'https://*.soundcloud.com/*'],
    })) as StateAndTabResponse;
    expect(syncOptionalSiteScripts).toHaveBeenCalledTimes(1);
    expect(ensureContentScriptInjected).toHaveBeenCalledWith(55);
    expect(scActive.tabStatus.supported).toBe(true);
    expect(scActive.tabStatus.platform).toBe('soundcloud');
    expect(scActive.tabStatus.optionalSite?.granted).toBe(true);
  });
});
