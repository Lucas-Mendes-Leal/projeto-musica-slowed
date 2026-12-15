import { describe, expect, it, vi } from 'vitest';
import { getPresetById } from '@slowcore/audio-presets';
import {
  createBackgroundController,
  type BackgroundTabCaptureAdapter,
} from '../../src/background/router.js';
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

  it('reconecta a aba do YouTube aberta antes de a extensao ser recarregada (Repetir volta a aparecer)', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    let injected = false;
    const sendToTabSpy = vi.fn(async (_tabId: number, message: ContentMessage) => {
      if (!injected || message.type !== 'GET_TAB_STATUS') return null;
      return {
        supported: true,
        platform: 'youtube',
        videoKey: 'youtube:abc',
        trackTitle: 'Video',
        hasVideoElement: true,
        adPlaying: false,
        audioContextState: 'running',
        rememberedForVideo: false,
        settings: getPresetById('normal').settings,
      };
    });
    const ensureContentScriptInjected = vi.fn(async () => {
      injected = true;
      return true;
    });
    const controller = createBackgroundController({
      repository,
      getActiveTab: async () => ({ id: 7, url: 'https://www.youtube.com/watch?v=abc' }),
      sendToTab: <T>(tabId: number, message: ContentMessage) =>
        sendToTabSpy(tabId, message) as Promise<T | null>,
      ensureContentScriptInjected,
    });

    const state = (await controller.handleMessage({ type: 'GET_STATE' })) as StateAndTabResponse;
    expect(ensureContentScriptInjected).toHaveBeenCalledWith(7);
    expect(state.tabStatus.supported).toBe(true);
    expect(state.tabStatus.platform).toBe('youtube');

    // com o script vivo, nao injeta de novo
    await controller.handleMessage({ type: 'GET_STATE' });
    expect(ensureContentScriptInjected).toHaveBeenCalledTimes(1);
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

  it('gerencia Modo Compatibilidade (tabCapture + compat rate) em sites DRM e rejeita abas restritas/indisponiveis', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    let activeTab: { id?: number; url?: string } | null = {
      id: 88,
      url: 'https://open.spotify.com/track/xyz',
    };

    let captureAvailable = true;
    let captureState = {
      active: false,
      tabId: null as number | null,
      audioContextState: 'uninitialized' as AudioContextState | 'uninitialized',
      settings: getPresetById('normal').settings,
    };
    let rateState = {
      speedControlActive: false,
      trackedMediaCount: 0,
    };

    const tabCapture: BackgroundTabCaptureAdapter = {
      isAvailable: () => captureAvailable,
      getStatus: async () => captureState,
      startCapture: vi.fn(async (tabId, settings) => {
        captureState = {
          active: true,
          tabId,
          audioContextState: 'running',
          settings,
        };
        return captureState;
      }),
      applySettings: vi.fn(async (settings) => {
        captureState = { ...captureState, settings };
        return captureState;
      }),
      stopCapture: vi.fn(async () => {
        captureState = {
          active: false,
          tabId: null,
          audioContextState: 'uninitialized',
          settings: getPresetById('normal').settings,
        };
      }),
      applyCompatMediaRate: vi.fn(async (_tabId, settings) => {
        const control =
          settings.enabled &&
          settings.presetId !== 'normal' &&
          (Math.abs(settings.speed - 1) > 0.001 || !settings.preservePitch);
        rateState = {
          speedControlActive: control,
          trackedMediaCount: 1,
        };
        return rateState;
      }),
      getCompatMediaRateStatus: vi.fn(async () => rateState),
      releaseCompatMediaRate: vi.fn(async () => {
        rateState = { speedControlActive: false, trackedMediaCount: 0 };
      }),
    };

    const controller = createBackgroundController({
      repository,
      getActiveTab: async () => activeTab,
      sendToTab: async () => null,
      tabCapture,
    });

    // 1. Antes da captura manual: Spotify Web fica DRM-restrito com tabCapture disponivel sob demanda
    const initial = (await controller.handleMessage({
      type: 'GET_STATE',
    })) as StateAndTabResponse;
    expect(initial.tabStatus.supported).toBe(false);
    expect(initial.tabStatus.drmRestricted?.serviceName).toBe('Spotify Web');
    expect(initial.tabStatus.tabCapture?.available).toBe(true);
    expect(initial.tabStatus.tabCapture?.active).toBe(false);

    // 2. Clique manual inicia captura e ativa preset slowed-reverb automaticamente
    const started = (await controller.handleMessage({
      type: 'START_TAB_CAPTURE',
      tabId: 88,
      streamId: 'stream-88',
    })) as StateAndTabResponse;
    expect(started.tabStatus.supported).toBe(true);
    expect(started.tabStatus.platform).toBe('tab-capture');
    expect(started.tabStatus.settings.presetId).toBe('slowed-reverb');
    expect(started.tabStatus.tabCapture).toMatchObject({
      active: true,
      speedControlActive: true,
      trackedMediaCount: 1,
      serviceLabel: 'Spotify Web',
    });

    // 3. Troca preset para Nightcore e aciona atalho de toggle
    const afterNightcore = (await controller.handleMessage({
      type: 'SET_GLOBAL_SETTINGS',
      settings: getPresetById('nightcore').settings,
    })) as StateAndTabResponse;
    expect(afterNightcore.tabStatus.settings.presetId).toBe('nightcore');
    expect(tabCapture.applySettings).toHaveBeenCalled();

    const toggledOff = await controller.handleCommand(COMMAND_TOGGLE_EFFECT);
    expect(toggledOff?.enabled).toBe(false);

    // 4. Encerramento manual libera velocidade e volta para aviso DRM sem captura ativa
    const stopped = (await controller.handleMessage({
      type: 'STOP_TAB_CAPTURE',
    })) as StateAndTabResponse;
    expect(stopped.tabStatus.supported).toBe(false);
    expect(stopped.tabStatus.drmRestricted?.serviceName).toBe('Spotify Web');
    expect(tabCapture.releaseCompatMediaRate).toHaveBeenCalledWith(88);

    // 5. TAB_CAPTURE_ENDED para outra aba nao derruba captura da aba atual
    await controller.handleMessage({
      type: 'START_TAB_CAPTURE',
      tabId: 88,
      streamId: 'stream-88b',
    });
    await controller.handleMessage({ type: 'TAB_CAPTURE_ENDED', tabId: 999 });
    expect((await tabCapture.getStatus()).active).toBe(true);

    // 6. Paginas chrome:// e navegadores sem tabCapture (Firefox Android) sao rejeitados
    activeTab = { id: 90, url: 'chrome://extensions' };
    const blockedUrl = await controller.handleMessage({ type: 'START_TAB_CAPTURE' });
    expect(blockedUrl).toMatchObject({ error: expect.stringMatching(/não é possível capturar/i) });

    captureAvailable = false;
    activeTab = { id: 88, url: 'https://open.spotify.com/track/xyz' };
    const unavailable = await controller.handleMessage({ type: 'START_TAB_CAPTURE' });
    expect(unavailable).toMatchObject({ error: expect.stringMatching(/indisponível/i) });
  });
});

describe('background router · Fase 10 (repetir)', () => {
  function createLoopTab(rememberedForVideo: boolean) {
    let status: TabMediaStatus = {
      supported: true,
      platform: 'youtube',
      videoKey: 'youtube:abc12345678',
      trackTitle: 'Faixa Teste',
      hasVideoElement: true,
      adPlaying: false,
      audioContextState: 'running',
      rememberedForVideo,
      settings: getPresetById('slowed-reverb').settings,
      loop: { repeatTrack: false, section: null, sectionActive: false },
      currentTime: 12,
      duration: 200,
    };
    const spy = vi.fn(
      async (_tabId: number, message: ContentMessage): Promise<TabMediaStatus | null> => {
        if (message.type === 'SET_LOOP') {
          status = { ...status, loop: message.loop };
        } else if (message.type === 'MARK_LOOP_POINT') {
          status = {
            ...status,
            loop: {
              repeatTrack: false,
              section: { start: message.point === 'start' ? 12 : 0, end: 200 },
              sectionActive: false,
            },
          };
        }
        return status;
      },
    );
    return {
      spy,
      sendToTab: <T>(tabId: number, message: ContentMessage) =>
        spy(tabId, message) as Promise<T | null>,
    };
  }

  it('repassa "Repetir música" à aba do YouTube e devolve o estado novo', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    const tab = createLoopTab(false);
    const controller = createBackgroundController({
      repository,
      getActiveTab: async () => ({ id: 7, url: 'https://www.youtube.com/watch?v=abc12345678' }),
      sendToTab: tab.sendToTab,
    });

    const loop = { repeatTrack: true, section: null, sectionActive: false };
    const response = (await controller.handleMessage({
      type: 'SET_TAB_LOOP',
      loop,
    })) as StateAndTabResponse;

    expect(tab.spy).toHaveBeenCalledWith(7, { type: 'SET_LOOP', loop });
    expect(response.tabStatus.loop?.repeatTrack).toBe(true);
    expect(response.tabStatus.tabUrl).toBe('https://www.youtube.com/watch?v=abc12345678');
    // sem "Lembrar música", nada é guardado
    expect(response.state.perVideoSettings['youtube:abc12345678']).toBeUndefined();
  });

  it('com "Lembrar música" ligado, guarda a repetição junto', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    await repository.rememberVideoSettings(
      'youtube:abc12345678',
      getPresetById('slowed-reverb').settings,
      'Faixa Teste',
    );
    const tab = createLoopTab(true);
    const controller = createBackgroundController({
      repository,
      getActiveTab: async () => ({ id: 7, url: 'https://www.youtube.com/watch?v=abc12345678' }),
      sendToTab: tab.sendToTab,
    });

    const response = (await controller.handleMessage({
      type: 'MARK_TAB_LOOP_POINT',
      point: 'start',
    })) as StateAndTabResponse;

    expect(tab.spy).toHaveBeenCalledWith(7, { type: 'MARK_LOOP_POINT', point: 'start' });
    expect(response.state.perVideoSettings['youtube:abc12345678']?.loop?.section).toEqual({
      start: 12,
      end: 200,
    });
    const resolved = await repository.resolveSettingsForVideo('youtube:abc12345678');
    expect(resolved.loop?.section).toEqual({ start: 12, end: 200 });
  });

  it('em aba sem vídeo suportado não manda nada', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    const tab = createLoopTab(false);
    const controller = createBackgroundController({
      repository,
      getActiveTab: async () => ({ id: 3, url: 'https://www.google.com/' }),
      sendToTab: tab.sendToTab,
    });

    const response = (await controller.handleMessage({
      type: 'SET_TAB_LOOP',
      loop: { repeatTrack: true, section: null, sectionActive: false },
    })) as StateAndTabResponse;

    expect(tab.spy).not.toHaveBeenCalled();
    expect(response.tabStatus.supported).toBe(false);
  });

  it('REMEMBER_LOOP_FOR_VIDEO atualiza só música já lembrada', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    const controller = createBackgroundController({
      repository,
      getActiveTab: async () => null,
      sendToTab: async () => null,
    });
    const loop = { repeatTrack: true, section: null, sectionActive: false };

    const before = (await controller.handleMessage({
      type: 'REMEMBER_LOOP_FOR_VIDEO',
      videoKey: 'youtube:abc12345678',
      loop,
    })) as StateAndTabResponse;
    expect(before.state.perVideoSettings['youtube:abc12345678']).toBeUndefined();

    await repository.rememberVideoSettings(
      'youtube:abc12345678',
      getPresetById('nightcore').settings,
    );
    const after = (await controller.handleMessage({
      type: 'REMEMBER_LOOP_FOR_VIDEO',
      videoKey: 'youtube:abc12345678',
      loop,
    })) as StateAndTabResponse;
    expect(after.state.perVideoSettings['youtube:abc12345678']?.loop).toEqual(loop);
  });

  it('REMEMBER_FOR_VIDEO com repetição grava as duas coisas', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    const controller = createBackgroundController({
      repository,
      getActiveTab: async () => null,
      sendToTab: async () => null,
    });
    const loop = { repeatTrack: false, section: { start: 10, end: 30 }, sectionActive: true };

    const response = (await controller.handleMessage({
      type: 'REMEMBER_FOR_VIDEO',
      videoKey: 'youtube:abc12345678',
      settings: getPresetById('nightcore').settings,
      loop,
    })) as StateAndTabResponse;

    expect(response.state.perVideoSettings['youtube:abc12345678']?.loop).toEqual(loop);
  });
});
