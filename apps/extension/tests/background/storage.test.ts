import { describe, expect, it } from 'vitest';
import {
  PresetValidationError,
  combinePresets,
  getPresetById,
  serializePresetJson,
  type CustomPreset,
} from '@slowcore/audio-presets';
import {
  ExtensionStorageRepository,
  STORAGE_KEY,
  computeNextQuickPreset,
  computeToggledSettings,
  createDefaultStorageState,
  mergeSettingsPatch,
  prunePerVideoSettings,
  type StorageAreaLike,
} from '../../src/background/storage.js';

function createMemoryStorage(initial: Record<string, unknown> = {}): StorageAreaLike {
  let store: Record<string, unknown> = { ...initial };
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

describe('storage helpers', () => {
  it('calcula toggle preservando ajustes manuais e usando lastActivePresetId quando em normal', () => {
    const slowed = getPresetById('slowed-reverb').settings;
    const off = computeToggledSettings(slowed, 'nightcore');
    expect(off.enabled).toBe(false);
    expect(off.speed).toBe(0.85);
    expect(off.presetId).toBe('slowed-reverb');

    const backOn = computeToggledSettings(off, 'nightcore');
    expect(backOn.enabled).toBe(true);
    expect(backOn.speed).toBe(0.85);
    expect(backOn.presetId).toBe('slowed-reverb');

    const normal = getPresetById('normal').settings;
    const fromNormal = computeToggledSettings(normal, 'nightcore');
    expect(fromNormal.enabled).toBe(true);
    expect(fromNormal.presetId).toBe('nightcore');
  });

  it('alterna preset rapido entre slowed-reverb e nightcore', () => {
    const normal = getPresetById('normal').settings;
    const first = computeNextQuickPreset(normal);
    expect(first.presetId).toBe('slowed-reverb');
    expect(first.enabled).toBe(true);

    const second = computeNextQuickPreset(first);
    expect(second.presetId).toBe('nightcore');
    expect(second.enabled).toBe(true);

    const third = computeNextQuickPreset(second);
    expect(third.presetId).toBe('slowed-reverb');
  });

  it('aplica poda LRU mantendo os mais recentes por updatedAt', () => {
    const base = getPresetById('slowed-reverb').settings;
    const pruned = prunePerVideoSettings(
      {
        'youtube:v1': { videoKey: 'youtube:v1', settings: base, updatedAt: 100 },
        'youtube:v2': { videoKey: 'youtube:v2', settings: base, updatedAt: 300 },
        'youtube:v3': { videoKey: 'youtube:v3', settings: base, updatedAt: 200 },
      },
      2,
    );

    expect(Object.keys(pruned)).toEqual(['youtube:v2', 'youtube:v3']);
  });
});

describe('ExtensionStorageRepository', () => {
  it('retorna estado inicial limpo e sanitiza dados corrompidos no storage', async () => {
    const emptyRepo = new ExtensionStorageRepository(createMemoryStorage());
    const initial = await emptyRepo.loadState();
    expect(initial).toEqual(createDefaultStorageState());

    const corruptedStorage = createMemoryStorage({
      [STORAGE_KEY]: {
        activeSettings: {
          presetId: 'inexistente',
          enabled: true,
          speed: 9.9,
          reverbRoom: 'hall',
          reverbWet: 5.0,
        },
        lastActivePresetId: 'normal',
        perVideoSettings: {
          'youtube:abc': {
            videoKey: 'youtube:abc',
            settings: { presetId: 'nightcore', enabled: true, speed: 5 },
            updatedAt: 123,
          },
          lixo: 'nao-e-objeto',
        },
        customPresets: [
          { id: '', name: 'Invalido', settings: {} },
          {
            id: 'ok-1',
            name: '  Meu Som  ',
            createdAt: '2026-12-07T10:00:00.000Z',
            settings: { presetId: 'custom', enabled: true, speed: 0.88 },
          },
        ],
      },
    });

    const repo = new ExtensionStorageRepository(corruptedStorage);
    const loaded = await repo.loadState();
    expect(loaded.activeSettings.presetId).toBe('normal');
    expect(loaded.activeSettings.speed).toBe(1.5);
    expect(loaded.activeSettings.reverbWet).toBe(0.8);
    expect(loaded.lastActivePresetId).toBe('slowed-reverb');
    expect(loaded.perVideoSettings['youtube:abc']?.settings.speed).toBe(1.5);
    expect(loaded.perVideoSettings['lixo']).toBeUndefined();
    expect(loaded.customPresets).toHaveLength(1);
    expect(loaded.customPresets[0]?.name).toBe('Meu Som');
  });

  it('lembra, resolve, esquece e aplica limite LRU em perVideoSettings', async () => {
    const repo = new ExtensionStorageRepository(createMemoryStorage(), 3);
    await repo.setActiveSettings(getPresetById('daycore').settings);

    const fallback = await repo.resolveSettingsForVideo('youtube:nao-salvo');
    expect(fallback.rememberedForVideo).toBe(false);
    expect(fallback.settings.presetId).toBe('daycore');

    await repo.rememberVideoSettings('youtube:1', getPresetById('slowed-reverb').settings, 'Som 1', 10);
    await repo.rememberVideoSettings('youtube:2', getPresetById('nightcore').settings, 'Som 2', 20);
    await repo.rememberVideoSettings('youtube:3', getPresetById('lofi').settings, 'Som 3', 30);
    await repo.rememberVideoSettings('youtube:4', getPresetById('sped-up').settings, 'Som 4', 40);

    const resolved1 = await repo.resolveSettingsForVideo('youtube:1');
    expect(resolved1.rememberedForVideo).toBe(false);

    const resolved2 = await repo.resolveSettingsForVideo('youtube:2');
    expect(resolved2.rememberedForVideo).toBe(true);
    expect(resolved2.settings.presetId).toBe('nightcore');

    await repo.forgetVideoSettings('youtube:2');
    const afterForget = await repo.resolveSettingsForVideo('youtube:2');
    expect(afterForget.rememberedForVideo).toBe(false);
  });

  it('salva, remove e importa presets customizados validos e rejeita JSON invalido', async () => {
    const repo = new ExtensionStorageRepository(createMemoryStorage());
    const presetA: CustomPreset = {
      id: 'p-1',
      name: 'Vibe Noturna',
      createdAt: '2026-12-07T15:00:00.000Z',
      settings: {
        ...getPresetById('slowed-reverb').settings,
        presetId: 'custom',
        speed: 0.82,
      },
    };

    const saved = await repo.saveCustomPreset(presetA);
    expect(saved.customPresets).toHaveLength(1);

    const presetB: CustomPreset = {
      id: 'p-2',
      name: 'Nightcore Limpo',
      createdAt: '2026-12-07T15:05:00.000Z',
      settings: {
        ...getPresetById('nightcore').settings,
        presetId: 'custom',
        speed: 1.22,
      },
    };
    const json = serializePresetJson([presetA, presetB], '2026-12-07T15:10:00.000Z');
    const imported = await repo.importCustomPresets(json);
    expect(imported.importedCount).toBe(2);
    expect(imported.state.customPresets).toHaveLength(2);

    const afterDelete = await repo.deleteCustomPreset('p-1');
    expect(afterDelete.customPresets).toHaveLength(1);
    expect(afterDelete.customPresets[0]?.id).toBe('p-2');

    await expect(repo.importCustomPresets('{invalido')).rejects.toThrowError(
      PresetValidationError,
    );
  });

  it('persiste family e activeCustomPresetId e limpa quando troca para preset oficial ou exclui', async () => {
    const repo = new ExtensionStorageRepository(createMemoryStorage());
    const preset: CustomPreset = {
      id: 'p-cat',
      name: 'Meu Acelerado',
      family: 'nightcore',
      createdAt: '2026-12-08T13:00:00.000Z',
      settings: {
        ...getPresetById('nightcore').settings,
        presetId: 'custom',
        speed: 1.21,
      },
    };

    const afterSave = await repo.saveCustomPreset(preset);
    expect(afterSave.customPresets[0]?.family).toBe('nightcore');

    const afterSelect = await repo.setActiveSettings(preset.settings, preset.id);
    expect(afterSelect.activeCustomPresetId).toBe('p-cat');

    // Mexer manualmente sem ID limpa o preset salvo selecionado
    const afterManual = await repo.setActiveSettings(
      { ...preset.settings, speed: 1.25 },
      null,
    );
    expect(afterManual.activeCustomPresetId).toBeNull();

    // Selecionar e depois excluir o preset salvo limpa activeCustomPresetId
    await repo.setActiveSettings(preset.settings, preset.id);
    const afterDelete = await repo.deleteCustomPreset('p-cat');
    expect(afterDelete.activeCustomPresetId).toBeNull();
  });
});

describe('mistura velocidade + ambiente no armazenamento (Fase 6.2)', () => {
  const mixed = combinePresets('nightcore', 'underwater');

  it('um preset novo inteiro nao herda o ambiente da mistura anterior', () => {
    const next = mergeSettingsPatch(mixed, getPresetById('slowed-reverb').settings);
    expect(next).toEqual(getPresetById('slowed-reverb').settings);
    expect(next.ambienceId).toBeUndefined();
  });

  it('chuva e fita nao grudam no proximo preset (bug da Etapa 6.4)', () => {
    const rain = getPresetById('rain').settings;
    const next = mergeSettingsPatch(rain, getPresetById('nightcore').settings);
    expect(next).toEqual(getPresetById('nightcore').settings);
    expect(next).not.toHaveProperty('rainLevel');
    const afterTape = mergeSettingsPatch(combinePresets('slowed-reverb', 'cassette'), getPresetById('lofi').settings);
    expect(afterTape).toEqual(getPresetById('lofi').settings);
    // ajuste parcial mantem a textura
    expect(mergeSettingsPatch(rain, { enabled: false }).rainLevel).toBe(0.5);
  });

  it('um ajuste parcial (ex.: desligar) mantem a mistura', () => {
    const off = mergeSettingsPatch(mixed, { enabled: false });
    expect(off.ambienceId).toBe('underwater');
    expect(off.enabled).toBe(false);
  });

  it('o atalho Ligar depois do Normal volta na ultima mistura', () => {
    const normal = getPresetById('normal').settings;
    expect(computeToggledSettings(normal, 'nightcore', 'underwater')).toEqual(mixed);
    expect(computeToggledSettings(normal, 'nightcore')).toEqual(
      getPresetById('nightcore').settings,
    );
    // ambiente lembrado so vale junto de preset de velocidade
    expect(computeToggledSettings(normal, 'lofi', 'underwater')).toEqual(
      getPresetById('lofi').settings,
    );
  });

  it('guarda a ultima mistura ligada e a lembranca por musica', async () => {
    const repo = new ExtensionStorageRepository(createMemoryStorage());
    let state = await repo.setActiveSettings(mixed);
    expect(state.activeSettings).toEqual(mixed);
    expect(state.lastActivePresetId).toBe('nightcore');
    expect(state.lastActiveAmbienceId).toBe('underwater');

    state = await repo.setActiveSettings(getPresetById('normal').settings);
    expect(state.lastActiveAmbienceId).toBe('underwater');

    state = await repo.rememberVideoSettings('youtube:abc', mixed, 'Faixa', 10);
    expect(state.perVideoSettings['youtube:abc']?.settings).toEqual(mixed);

    state = await repo.setActiveSettings(getPresetById('sped-up').settings);
    expect(state.lastActiveAmbienceId).toBeNull();

    const reloaded = await repo.loadState();
    expect(reloaded.perVideoSettings['youtube:abc']?.settings.ambienceId).toBe('underwater');
  });

  it('descarta ambiente invalido salvo no armazenamento', async () => {
    const repo = new ExtensionStorageRepository(
      createMemoryStorage({
        [STORAGE_KEY]: {
          activeSettings: { ...mixed, ambienceId: 'nightcore' },
          lastActivePresetId: 'nightcore',
          lastActiveAmbienceId: 'disco-voador',
        },
      }),
    );
    const state = await repo.loadState();
    expect(state.activeSettings.ambienceId).toBeUndefined();
    expect(state.lastActiveAmbienceId).toBeNull();
  });
});


describe('mistura de 2 ambientes no armazenamento (Fase 7)', () => {
  const double = combinePresets('slowed-reverb', 'bass-boost', 'rain');

  it('atalho Ligar volta com os dois ambientes', async () => {
    const repo = new ExtensionStorageRepository(createMemoryStorage());
    let state = await repo.setActiveSettings(double);
    expect(state.lastActiveAmbienceId).toBe('bass-boost');
    expect(state.lastActiveSecondAmbienceId).toBe('rain');

    state = await repo.setActiveSettings(getPresetById('normal').settings);
    expect(state.lastActiveSecondAmbienceId).toBe('rain');
    expect(
      computeToggledSettings(
        state.activeSettings,
        state.lastActivePresetId,
        state.lastActiveAmbienceId ?? null,
        state.lastActiveSecondAmbienceId ?? null,
      ),
    ).toEqual(double);

    state = await repo.setActiveSettings(combinePresets('nightcore', 'lofi'));
    expect(state.lastActiveSecondAmbienceId).toBeNull();
  });

  it('lembranca por musica guarda os dois e preset novo inteiro limpa o segundo', async () => {
    const repo = new ExtensionStorageRepository(createMemoryStorage());
    const state = await repo.rememberVideoSettings('youtube:dupla', double, 'Faixa', 10);
    expect(state.perVideoSettings['youtube:dupla']?.settings).toEqual(double);
    const reloaded = await repo.loadState();
    expect(reloaded.perVideoSettings['youtube:dupla']?.settings.secondAmbienceId).toBe('rain');

    const single = combinePresets('nightcore', 'lofi');
    expect(mergeSettingsPatch(double, single)).toEqual(single);
  });

  it('descarta segundo ambiente invalido salvo no armazenamento', async () => {
    const repo = new ExtensionStorageRepository(
      createMemoryStorage({
        [STORAGE_KEY]: {
          activeSettings: { ...double, secondAmbienceId: 'phonk-drive' },
          lastActivePresetId: 'slowed-reverb',
          lastActiveAmbienceId: 'bass-boost',
          lastActiveSecondAmbienceId: 'disco-voador',
        },
      }),
    );
    const state = await repo.loadState();
    expect(state.activeSettings.secondAmbienceId).toBeUndefined();
    expect(state.lastActiveSecondAmbienceId).toBeNull();
  });
});

describe('repetição lembrada por música (Fase 10)', () => {
  const loop = { repeatTrack: false, section: { start: 10, end: 30 }, sectionActive: true };

  it('lembra a repetição junto e devolve ao resolver a música', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    await repository.rememberVideoSettings(
      'youtube:abc',
      getPresetById('slowed-reverb').settings,
      'Faixa',
      1000,
      loop,
    );

    const resolved = await repository.resolveSettingsForVideo('youtube:abc');
    expect(resolved.rememberedForVideo).toBe(true);
    expect(resolved.loop).toEqual(loop);
  });

  it('mudar o efeito de uma música lembrada mantém a repetição', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    await repository.rememberVideoSettings('youtube:abc', getPresetById('slowed-reverb').settings, undefined, 1000, loop);
    await repository.rememberVideoSettings('youtube:abc', getPresetById('nightcore').settings);

    const resolved = await repository.resolveSettingsForVideo('youtube:abc');
    expect(resolved.settings.presetId).toBe('nightcore');
    expect(resolved.loop).toEqual(loop);
  });

  it('repetição desligada e sem trecho não é gravada', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    const state = await repository.rememberVideoSettings(
      'youtube:abc',
      getPresetById('slowed-reverb').settings,
      undefined,
      1000,
      { repeatTrack: false, section: null, sectionActive: false },
    );
    expect(state.perVideoSettings['youtube:abc']).not.toHaveProperty('loop');
  });

  it('rememberVideoLoop troca só a repetição e ignora música não lembrada', async () => {
    const repository = new ExtensionStorageRepository(createMemoryStorage());
    const untouched = await repository.rememberVideoLoop('youtube:nada', loop);
    expect(untouched.perVideoSettings).toEqual({});

    await repository.rememberVideoSettings('youtube:abc', getPresetById('slowed-reverb').settings, 'Faixa', 1000);
    const state = await repository.rememberVideoLoop('youtube:abc', loop);
    const entry = state.perVideoSettings['youtube:abc'];
    expect(entry?.loop).toEqual(loop);
    expect(entry?.title).toBe('Faixa');
    expect(entry?.updatedAt).toBe(1000);

    const cleared = await repository.rememberVideoLoop('youtube:abc', {
      repeatTrack: false,
      section: null,
      sectionActive: false,
    });
    expect(cleared.perVideoSettings['youtube:abc']).not.toHaveProperty('loop');
  });

  it('entradas antigas sem repetição continuam válidas e repetição estragada é descartada', async () => {
    const repository = new ExtensionStorageRepository(
      createMemoryStorage({
        [STORAGE_KEY]: {
          perVideoSettings: {
            'youtube:velho': {
              videoKey: 'youtube:velho',
              settings: getPresetById('slowed-reverb').settings,
              updatedAt: 5,
            },
            'youtube:estragado': {
              videoKey: 'youtube:estragado',
              settings: getPresetById('slowed-reverb').settings,
              updatedAt: 6,
              loop: { repeatTrack: 'sim', section: { start: 'x', end: 2 } },
            },
            'youtube:invertido': {
              videoKey: 'youtube:invertido',
              settings: getPresetById('slowed-reverb').settings,
              updatedAt: 7,
              loop: { repeatTrack: true, section: { start: 30, end: 10 }, sectionActive: true },
            },
          },
        },
      }),
    );

    const state = await repository.loadState();
    expect(state.perVideoSettings['youtube:velho']).not.toHaveProperty('loop');
    expect(state.perVideoSettings['youtube:estragado']).not.toHaveProperty('loop');
    expect(state.perVideoSettings['youtube:invertido']?.loop).toEqual({
      repeatTrack: true,
      section: { start: 10, end: 30 },
      sectionActive: true,
    });
    expect((await repository.resolveSettingsForVideo('youtube:velho')).loop).toBeUndefined();
  });
});
