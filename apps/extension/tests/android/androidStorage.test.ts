import { getPresetById, serializePresetJson } from '@slowcore/audio-presets';
import { describe, expect, it } from 'vitest';
import {
  AndroidLocalStorageStore,
  createBridgeCustomPresetSync,
  createLocalStoragePopupBridge,
  type KeyValueStorageLike,
  type SharedCustomPresetSync,
} from '../../src/android/androidStorage.js';
import type { StateAndTabResponse } from '../../src/shared/messages.js';

function createMemoryKeyValueStorage(): KeyValueStorageLike {
  const map = new Map<string, string>();
  return {
    getItem: (key) => map.get(key) ?? null,
    setItem: (key, value) => {
      map.set(key, value);
    },
  };
}

describe('AndroidLocalStorageStore & bridge', () => {
  it('persiste estado ativo, rateOnlyMode e aplica limite LRU por video', () => {
    const store = new AndroidLocalStorageStore(createMemoryKeyValueStorage(), 2);

    expect(store.loadState().rateOnlyMode).toBe(false);
    expect(store.setRateOnlyMode(true).rateOnlyMode).toBe(true);

    store.setActiveSettings(getPresetById('nightcore').settings);
    expect(store.loadState().activeSettings.presetId).toBe('nightcore');

    store.rememberVideoSettings('youtube:v1', getPresetById('slowed-reverb').settings, 'V1', 100);
    store.rememberVideoSettings('youtube:v2', getPresetById('lofi').settings, 'V2', 200);
    store.rememberVideoSettings('youtube:v3', getPresetById('daycore').settings, 'V3', 300);

    const state = store.loadState();
    expect(Object.keys(state.perVideoSettings)).toEqual(['youtube:v3', 'youtube:v2']);
    expect(store.resolveSettingsForVideo('youtube:v1').rememberedForVideo).toBe(false);
    expect(store.resolveSettingsForVideo('youtube:v2').settings.presetId).toBe('lofi');

    store.forgetVideoSettings('youtube:v2');
    expect(store.resolveSettingsForVideo('youtube:v2').rememberedForVideo).toBe(false);
  });

  it('atende mensagens do LocalStudioApp offline (presets JSON, toggle e presets customizados)', async () => {
    const store = new AndroidLocalStorageStore(createMemoryKeyValueStorage());
    const bridge = createLocalStoragePopupBridge(store);

    const initial = (await bridge.send({ type: 'GET_STATE' })) as StateAndTabResponse;
    expect(initial.state.activeSettings.presetId).toBe('normal');

    const cycled = (await bridge.send({
      type: 'CYCLE_QUICK_PRESET',
    })) as StateAndTabResponse;
    expect(cycled.state.activeSettings.presetId).toBe('slowed-reverb');

    const toggledOff = (await bridge.send({
      type: 'TOGGLE_ACTIVE_TAB',
    })) as StateAndTabResponse;
    expect(toggledOff.state.activeSettings.enabled).toBe(false);

    const exportedJson = serializePresetJson([
      {
        id: 'mobile-custom-1',
        name: 'Meu Slowed Celular',
        createdAt: '2026-12-07T18:00:00.000Z',
        settings: { ...getPresetById('slowed-reverb').settings, presetId: 'custom' },
      },
    ]);

    const imported = await bridge.send({
      type: 'IMPORT_CUSTOM_PRESETS',
      rawJson: exportedJson,
    });
    expect(imported).toMatchObject({ importedCount: 1 });
    expect(store.loadState().customPresets[0]?.name).toBe('Meu Slowed Celular');
    expect(await bridge.send({ type: 'OPEN_LOCAL_STUDIO' })).toEqual({ ok: true });
  });
  it('compartilha presets salvos entre abas pela lista nativa do app', () => {
    let nativeJson: string | null = null;
    let acceptWrites = true;
    const sharedSync: SharedCustomPresetSync = {
      load: () => nativeJson,
      save: (json) => {
        if (!acceptWrites) return false;
        nativeJson = json;
        return true;
      },
    };

    // Aba Arquivo Local salva um preset -> vai para a lista nativa
    const localTab = new AndroidLocalStorageStore(
      createMemoryKeyValueStorage(),
      undefined,
      sharedSync,
    );
    localTab.saveCustomPreset({
      id: 'custom-a',
      name: 'Meu Slowed',
      family: 'slowed',
      createdAt: '2026-01-01T00:00:00.000Z',
      settings: getPresetById('slowed-reverb').settings,
    });
    expect(JSON.parse(nativeJson ?? '[]')).toHaveLength(1);

    // Aba YouTube (outra origem, localStorage vazio) enxerga a mesma lista
    acceptWrites = false;
    const youtubeTab = new AndroidLocalStorageStore(
      createMemoryKeyValueStorage(),
      undefined,
      sharedSync,
    );
    const ytState = youtubeTab.setActiveSettings(
      { ...getPresetById('slowed-reverb').settings, presetId: 'custom', enabled: true },
      'custom-a',
    );
    expect(ytState.customPresets.map((p) => p.name)).toEqual(['Meu Slowed']);
    expect(ytState.activeCustomPresetId).toBe('custom-a');

    // Lista nativa corrompida nao derruba a aba: usa a ultima copia local valida
    nativeJson = '{"nao":"e lista"}';
    expect(youtubeTab.loadState().customPresets.map((p) => p.id)).toEqual(['custom-a']);
  });

  it('migra presets locais antigos para a lista nativa quando ela ainda esta vazia', () => {
    const storage = createMemoryKeyValueStorage();
    const legacy = new AndroidLocalStorageStore(storage, undefined, null);
    legacy.saveCustomPreset({
      id: 'custom-antigo',
      name: 'Preset antigo',
      createdAt: '2026-01-01T00:00:00.000Z',
      settings: getPresetById('lofi').settings,
    });

    let nativeJson: string | null = null;
    const upgraded = new AndroidLocalStorageStore(storage, undefined, {
      load: () => nativeJson,
      save: (json) => {
        nativeJson = json;
        return true;
      },
    });
    expect(upgraded.loadState().customPresets).toHaveLength(1);
    expect(JSON.parse(nativeJson ?? '[]')[0].id).toBe('custom-antigo');
  });

  it('cria a sincronia apenas quando a ponte Android expoe os dois metodos', () => {
    expect(createBridgeCustomPresetSync(null)).toBeNull();
    expect(createBridgeCustomPresetSync({ switchTab: () => undefined })).toBeNull();

    const sync = createBridgeCustomPresetSync({
      loadCustomPresetsJson: () => '',
      saveCustomPresetsJson: () => true,
    });
    expect(sync?.load()).toBeNull();
    expect(sync?.save('[]')).toBe(true);

    const throwing = createBridgeCustomPresetSync({
      loadCustomPresetsJson: () => {
        throw new Error('ponte indisponivel');
      },
      saveCustomPresetsJson: () => {
        throw new Error('ponte indisponivel');
      },
    });
    expect(throwing?.load()).toBeNull();
    expect(throwing?.save('[]')).toBe(false);
  });
});

describe('repetição lembrada no celular (Fase 10)', () => {
  const loop = { repeatTrack: true, section: { start: 5, end: 25 }, sectionActive: false };

  it('lembra, mantém ao trocar o efeito e devolve ao resolver', () => {
    const store = new AndroidLocalStorageStore(createMemoryKeyValueStorage());
    store.rememberVideoSettings('youtube:v1', getPresetById('slowed-reverb').settings, 'V1', 100, loop);
    store.rememberVideoSettings('youtube:v1', getPresetById('lofi').settings);

    const resolved = store.resolveSettingsForVideo('youtube:v1');
    expect(resolved.settings.presetId).toBe('lofi');
    expect(resolved.loop).toEqual(loop);
  });

  it('rememberVideoLoop só mexe em música já lembrada', () => {
    const store = new AndroidLocalStorageStore(createMemoryKeyValueStorage());
    expect(store.rememberVideoLoop('youtube:nada', loop).perVideoSettings).toEqual({});

    store.rememberVideoSettings('youtube:v1', getPresetById('slowed-reverb').settings, 'V1', 100);
    expect(store.rememberVideoLoop('youtube:v1', loop).perVideoSettings['youtube:v1']?.loop).toEqual(loop);
  });

  it('a ponte offline atende as mensagens novas sem quebrar', async () => {
    const store = new AndroidLocalStorageStore(createMemoryKeyValueStorage());
    const bridge = createLocalStoragePopupBridge(store);

    const remembered = (await bridge.send({
      type: 'REMEMBER_FOR_VIDEO',
      videoKey: 'youtube:v1',
      settings: getPresetById('nightcore').settings,
      loop,
    })) as StateAndTabResponse;
    expect(remembered.state.perVideoSettings['youtube:v1']?.loop).toEqual(loop);

    const setLoop = (await bridge.send({
      type: 'SET_TAB_LOOP',
      loop,
    })) as StateAndTabResponse;
    expect(setLoop.tabStatus.supported).toBe(false);

    const onlyLoop = await bridge.send({
      type: 'REMEMBER_LOOP_FOR_VIDEO',
      videoKey: 'youtube:v1',
      loop: { repeatTrack: false, section: null, sectionActive: false },
    });
    expect('state' in onlyLoop && onlyLoop.state.perVideoSettings['youtube:v1']).not.toHaveProperty('loop');
  });
});
