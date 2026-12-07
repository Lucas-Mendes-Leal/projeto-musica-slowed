import { describe, expect, it } from 'vitest';
import {
  DEFAULT_AUDIO_SETTINGS,
  OFFICIAL_PRESETS,
  OFFICIAL_PRESET_IDS,
  clampAudioSettings,
  getPresetById,
  isOfficialPresetId,
  isPresetId,
  isReverbRoomType,
} from '../src/index.js';

describe('OFFICIAL_PRESETS', () => {
  it('contem os 8 presets oficiais com IDs unicos e textos preenchidos', () => {
    expect(OFFICIAL_PRESETS).toHaveLength(8);

    const ids = OFFICIAL_PRESETS.map((preset) => preset.id);
    expect(new Set(ids).size).toBe(8);
    expect(ids).toEqual([...OFFICIAL_PRESET_IDS]);

    for (const preset of OFFICIAL_PRESETS) {
      expect(preset.label.trim().length).toBeGreaterThan(0);
      expect(preset.shortLabel.trim().length).toBeGreaterThan(0);
      expect(preset.description.trim().length).toBeGreaterThan(0);
    }
  });

  it('todos os presets oficiais ja respeitam clampAudioSettings sem alteracoes', () => {
    for (const preset of OFFICIAL_PRESETS) {
      expect(clampAudioSettings(preset.settings)).toEqual(preset.settings);
    }
  });

  it('preset normal mantem audio original em bypass limpo', () => {
    const normal = getPresetById('normal');
    expect(normal.settings).toEqual(DEFAULT_AUDIO_SETTINGS);
    expect(normal.settings.enabled).toBe(false);
    expect(normal.settings.speed).toBe(1);
    expect(normal.settings.reverbRoom).toBe('none');
    expect(normal.settings.reverbWet).toBe(0);
    expect(normal.autoBpm).toBeNull();
  });

  it('getPresetById retorna copia isolada e suporta custom', () => {
    const slowedA = getPresetById('slowed-reverb');
    slowedA.settings.speed = 0.55;
    if (slowedA.autoBpm) {
      slowedA.autoBpm.idealBpm = 999;
    }

    const slowedB = getPresetById('slowed-reverb');
    expect(slowedB.settings.speed).toBe(0.85);
    expect(slowedB.autoBpm?.idealBpm).toBe(84);

    const custom = getPresetById('custom');
    expect(custom.id).toBe('custom');
    expect(custom.settings.enabled).toBe(true);
    expect(custom.autoBpm).toBeNull();
  });

  it('type guards identificam IDs e salas validas e rejeitam invalidos', () => {
    expect(isOfficialPresetId('slowed-reverb')).toBe(true);
    expect(isOfficialPresetId('custom')).toBe(false);
    expect(isPresetId('custom')).toBe(true);
    expect(isPresetId('desconhecido')).toBe(false);
    expect(isReverbRoomType('cathedral')).toBe(true);
    expect(isReverbRoomType('arena')).toBe(false);
  });
});
