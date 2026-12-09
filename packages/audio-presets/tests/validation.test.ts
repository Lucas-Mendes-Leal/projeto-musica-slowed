import { describe, expect, it } from 'vitest';
import schema from '../schema/audio-settings.schema.json';
import {
  APP_IDENTIFIER,
  AMBIENCE_PRESET_IDS,
  AUDIO_LIMITS,
  CUSTOM_PRESET_FAMILIES,
  PRESET_IDS,
  PresetValidationError,
  REVERB_ROOM_TYPES,
  SCHEMA_VERSION,
  areAudioSettingsEqual,
  getPresetById,
  inferCustomPresetFamily,
  isCustomPresetFamily,
  parsePresetJson,
  resolveCustomPresetFamily,
  serializePresetJson,
  type CustomPreset,
} from '../src/index.js';

describe('serializePresetJson e parsePresetJson', () => {
  const samplePreset: CustomPreset = {
    id: 'meu-slowed-favorito',
    name: 'Meu Slowed Favorito',
    createdAt: '2026-12-07T16:30:00.000Z',
    settings: {
      ...getPresetById('slowed-reverb').settings,
      presetId: 'custom',
      bassBoostDb: 4.5,
    },
  };

  it('faz round-trip completo para 1 preset e multiplos presets', () => {
    const jsonSingle = serializePresetJson(samplePreset, '2026-12-07T16:35:00.000Z');
    const parsedSingle = parsePresetJson(jsonSingle);

    expect(parsedSingle.schemaVersion).toBe(SCHEMA_VERSION);
    expect(parsedSingle.app).toBe(APP_IDENTIFIER);
    expect(parsedSingle.exportedAt).toBe('2026-12-07T16:35:00.000Z');
    expect(parsedSingle.presets).toHaveLength(1);
    expect(parsedSingle.presets[0]).toEqual(samplePreset);

    const secondPreset: CustomPreset = {
      id: 'nightcore-suave',
      name: 'Nightcore Suave',
      createdAt: '2026-12-07T16:31:00.000Z',
      settings: {
        ...getPresetById('nightcore').settings,
        presetId: 'custom',
        speed: 1.2,
      },
    };

    const jsonMulti = serializePresetJson(
      [samplePreset, secondPreset],
      '2026-12-07T16:36:00.000Z',
    );
    const parsedMulti = parsePresetJson(jsonMulti);
    expect(parsedMulti.presets).toHaveLength(2);
    expect(parsedMulti.presets[1]).toEqual(secondPreset);
  });

  it('aplica clamp automatico ao importar configuracoes fora da faixa segura', () => {
    const raw = JSON.stringify({
      schemaVersion: 1,
      app: 'slowcore-studio',
      exportedAt: '2026-12-07T16:35:00.000Z',
      presets: [
        {
          id: 'extremo',
          name: 'Extremo',
          createdAt: '2026-12-07T16:35:00.000Z',
          settings: {
            presetId: 'custom',
            enabled: true,
            speed: 4.2,
            preservePitch: false,
            pitchSemitones: 15,
            reverbRoom: 'cathedral',
            reverbWet: 2.0,
            bassBoostDb: 50,
            midGainDb: -20,
            trebleGainDb: 20,
            highPassHz: 5000,
            lowPassHz: 100,
            saturation: 3,
            pan8dEnabled: true,
            pan8dRateHz: 5,
          },
        },
      ],
    });

    const parsed = parsePresetJson(raw);
    const imported = parsed.presets[0]!.settings;
    expect(imported.speed).toBe(AUDIO_LIMITS.speed.max);
    expect(imported.pitchSemitones).toBe(AUDIO_LIMITS.pitchSemitones.max);
    expect(imported.reverbWet).toBe(AUDIO_LIMITS.reverbWet.max);
    expect(imported.bassBoostDb).toBe(AUDIO_LIMITS.bassBoostDb.max);
    expect(imported.midGainDb).toBe(AUDIO_LIMITS.midGainDb.min);
    expect(imported.trebleGainDb).toBe(AUDIO_LIMITS.trebleGainDb.max);
    expect(imported.highPassHz).toBe(AUDIO_LIMITS.highPassHz.max);
    expect(imported.lowPassHz).toBe(AUDIO_LIMITS.lowPassHz.min);
    expect(imported.saturation).toBe(AUDIO_LIMITS.saturation.max);
    expect(imported.pan8dRateHz).toBe(AUDIO_LIMITS.pan8dRateHz.max);
  });

  it('rejeita payloads invalidos com PresetValidationError', () => {
    const invalidCases: Array<[string, string]> = [
      ['vazio', '   '],
      ['json quebrado', '{ nao e json'],
      ['schemaVersion invalida', JSON.stringify({ schemaVersion: 2, app: 'slowcore-studio', presets: [samplePreset] })],
      ['app invalido', JSON.stringify({ schemaVersion: 1, app: 'outro-app', presets: [samplePreset] })],
      ['presets vazio', JSON.stringify({ schemaVersion: 1, app: 'slowcore-studio', presets: [] })],
      [
        'nome vazio',
        JSON.stringify({
          schemaVersion: 1,
          app: 'slowcore-studio',
          presets: [{ ...samplePreset, name: '   ' }],
        }),
      ],
      [
        'nome acima de 60 chars',
        JSON.stringify({
          schemaVersion: 1,
          app: 'slowcore-studio',
          presets: [{ ...samplePreset, name: 'a'.repeat(61) }],
        }),
      ],
      [
        'settings ausente',
        JSON.stringify({
          schemaVersion: 1,
          app: 'slowcore-studio',
          presets: [{ id: 'x', name: 'Sem settings', createdAt: '2026-12-07T16:35:00.000Z' }],
        }),
      ],
    ];

    for (const [, payload] of invalidCases) {
      expect(() => parsePresetJson(payload)).toThrowError(PresetValidationError);
    }
  });

  it('mantem consistencia exata entre JSON Schema, AUDIO_LIMITS e enums', () => {
    const defs = schema.$defs;
    expect(defs.PresetId.enum).toEqual([...PRESET_IDS]);
    expect(defs.ReverbRoomType.enum).toEqual([...REVERB_ROOM_TYPES]);

    const props = defs.AudioSettings.properties;
    expect(props.speed.minimum).toBe(AUDIO_LIMITS.speed.min);
    expect(props.speed.maximum).toBe(AUDIO_LIMITS.speed.max);
    expect(props.pitchSemitones.minimum).toBe(AUDIO_LIMITS.pitchSemitones.min);
    expect(props.pitchSemitones.maximum).toBe(AUDIO_LIMITS.pitchSemitones.max);
    expect(props.reverbWet.minimum).toBe(AUDIO_LIMITS.reverbWet.min);
    expect(props.reverbWet.maximum).toBe(AUDIO_LIMITS.reverbWet.max);
    expect(props.bassBoostDb.minimum).toBe(AUDIO_LIMITS.bassBoostDb.min);
    expect(props.bassBoostDb.maximum).toBe(AUDIO_LIMITS.bassBoostDb.max);
    expect(props.midGainDb.minimum).toBe(AUDIO_LIMITS.midGainDb.min);
    expect(props.midGainDb.maximum).toBe(AUDIO_LIMITS.midGainDb.max);
    expect(props.trebleGainDb.minimum).toBe(AUDIO_LIMITS.trebleGainDb.min);
    expect(props.trebleGainDb.maximum).toBe(AUDIO_LIMITS.trebleGainDb.max);
    expect(props.highPassHz.minimum).toBe(AUDIO_LIMITS.highPassHz.min);
    expect(props.highPassHz.maximum).toBe(AUDIO_LIMITS.highPassHz.max);
    expect(props.lowPassHz.minimum).toBe(AUDIO_LIMITS.lowPassHz.min);
    expect(props.lowPassHz.maximum).toBe(AUDIO_LIMITS.lowPassHz.max);
    expect(props.saturation.minimum).toBe(AUDIO_LIMITS.saturation.min);
    expect(props.saturation.maximum).toBe(AUDIO_LIMITS.saturation.max);
    expect(props.pan8dRateHz.minimum).toBe(AUDIO_LIMITS.pan8dRateHz.min);
    expect(props.pan8dRateHz.maximum).toBe(AUDIO_LIMITS.pan8dRateHz.max);
    for (const field of ['wowFlutter', 'tapeHiss', 'rainLevel', 'stormLevel'] as const) {
      expect(props[field].minimum).toBe(AUDIO_LIMITS[field].min);
      expect(props[field].maximum).toBe(AUDIO_LIMITS[field].max);
    }
    expect(defs.AmbiencePresetId.enum).toEqual([...AMBIENCE_PRESET_IDS]);
    expect(defs.CustomPresetFamily.enum).toEqual([...CUSTOM_PRESET_FAMILIES]);
  });

  it('valida, infere e preserva categoria opcional (family) e compara settings com seguranca', () => {
    const presetWithFamily: CustomPreset = {
      id: 'custom-nightcore-clean',
      name: 'Nightcore Suave',
      family: 'nightcore',
      createdAt: '2026-12-08T12:00:00.000Z',
      settings: {
        ...getPresetById('nightcore').settings,
        presetId: 'custom',
        speed: 1.18,
      },
    };

    const json = serializePresetJson(presetWithFamily, '2026-12-08T12:05:00.000Z');
    const parsed = parsePresetJson(json);
    expect(parsed.presets[0]).toEqual(presetWithFamily);
    expect(resolveCustomPresetFamily(parsed.presets[0]!)).toBe('nightcore');

    expect(isCustomPresetFamily('slowed')).toBe(true);
    expect(isCustomPresetFamily('invalido')).toBe(false);
    expect(inferCustomPresetFamily({ speed: 0.85 })).toBe('slowed');
    expect(inferCustomPresetFamily({ speed: 1.22 })).toBe('nightcore');
    expect(inferCustomPresetFamily({ speed: 1.0 })).toBe('atmospheric');

    expect(
      resolveCustomPresetFamily({
        settings: { ...getPresetById('lofi').settings, speed: 0.95 },
      }),
    ).toBe('slowed');

    expect(() =>
      parsePresetJson(
        JSON.stringify({
          schemaVersion: 1,
          app: 'slowcore-studio',
          exportedAt: '2026-12-08T12:00:00.000Z',
          presets: [{ ...samplePreset, family: 'invalida' }],
        }),
      ),
    ).toThrowError(PresetValidationError);

    const a = { ...getPresetById('slowed-reverb').settings, presetId: 'custom' as const };
    const b = { ...a, speed: 0.85001 };
    const c = { ...a, speed: 0.9 };
    expect(areAudioSettingsEqual(a, b)).toBe(true);
    expect(areAudioSettingsEqual(a, c)).toBe(false);
  });
});
