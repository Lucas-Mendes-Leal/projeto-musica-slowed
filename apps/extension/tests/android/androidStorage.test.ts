import { getPresetById, serializePresetJson } from '@slowcore/audio-presets';
import { describe, expect, it } from 'vitest';
import {
  AndroidLocalStorageStore,
  createLocalStoragePopupBridge,
  type KeyValueStorageLike,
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
});
