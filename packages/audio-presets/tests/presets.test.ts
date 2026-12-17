import { describe, expect, it } from 'vitest';
import officialPresetsJson from '../schema/official-presets.json';
import audioLimitsJson from '../schema/audio-limits.json';
import { buildAudioLimitsExport } from '../src/limitsExport.js';
import presetCombinationsJson from '../schema/preset-combinations.json';
import {
  DEFAULT_AUDIO_SETTINGS,
  OFFICIAL_PRESETS,
  OFFICIAL_PRESET_IDS,
  clampAudioSettings,
  getPresetById,
  isOfficialPresetId,
  isPresetId,
  isReverbRoomType,
  buildPresetCombinations,
} from '../src/index.js';

describe('OFFICIAL_PRESETS', () => {
  it('contem os 19 presets oficiais com IDs unicos e textos preenchidos', () => {
    expect(OFFICIAL_PRESETS).toHaveLength(19);

    const ids = OFFICIAL_PRESETS.map((preset) => preset.id);
    expect(new Set(ids).size).toBe(19);
    expect(ids).toEqual([...OFFICIAL_PRESET_IDS]);

    for (const preset of OFFICIAL_PRESETS) {
      expect(preset.label.trim().length).toBeGreaterThan(0);
      expect(preset.shortLabel.trim().length).toBeGreaterThan(0);
      expect(preset.description.trim().length).toBeGreaterThan(0);
    }
  });

  it('ambientes novos (Fase 6.0) mantem a velocidade original e ficam dentro dos limites seguros', () => {
    const mall = getPresetById('empty-mall').settings;
    expect(mall.speed).toBe(1);
    expect(mall.reverbRoom).toBe('cathedral');
    expect(mall.lowPassHz).toBeLessThanOrEqual(8000);

    const hall = getPresetById('concert-hall').settings;
    expect(hall.speed).toBe(1);
    expect(hall.reverbRoom).toBe('hall');

    const phonk = getPresetById('phonk-drive').settings;
    expect(phonk.speed).toBe(1);
    expect(phonk.bassBoostDb).toBeLessThanOrEqual(7);
    expect(phonk.saturation).toBeGreaterThan(0.3);
    expect(phonk.saturation).toBeLessThanOrEqual(0.5);

    for (const id of ['empty-mall', 'concert-hall', 'phonk-drive'] as const) {
      const preset = getPresetById(id);
      expect(preset.family).toBe('atmospheric');
      expect(preset.autoBpm).toBeNull();
      expect(preset.settings.reverbWet).toBeLessThanOrEqual(0.6);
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

  it('calibra fielmente Daycore, Sped Up, Nightcore, Slowed e variacoes DSP', () => {
    const daycore = getPresetById('daycore').settings;
    expect(daycore.speed).toBe(0.81);
    expect(daycore.preservePitch).toBe(false);
    expect(daycore.reverbRoom).toBe('none');
    expect(daycore.reverbWet).toBe(0);

    const spedUp = getPresetById('sped-up').settings;
    expect(spedUp.speed).toBe(1.15);
    expect(spedUp.reverbRoom).toBe('none');
    expect(spedUp.reverbWet).toBe(0);

    const nightcore = getPresetById('nightcore').settings;
    expect(nightcore.speed).toBe(1.28);
    expect(nightcore.preservePitch).toBe(false);

    const superSlowed = getPresetById('super-slowed').settings;
    const ultraSlowed = getPresetById('ultra-slowed').settings;
    expect(superSlowed.speed).toBe(0.76);
    expect(superSlowed.reverbRoom).toBe('hall');
    expect(ultraSlowed.speed).toBe(0.68);
    expect(ultraSlowed.reverbRoom).toBe('cathedral');

    const lofi = getPresetById('lofi').settings;
    expect(lofi.saturation).toBeGreaterThan(0);
    expect(lofi.highPassHz).toBeGreaterThan(20);

    const muffled = getPresetById('muffled').settings;
    expect(muffled.lowPassHz).toBeLessThan(1200);

    const underwater = getPresetById('underwater').settings;
    expect(underwater.lowPassHz).toBeLessThan(700);
    expect(underwater.reverbRoom).toBe('dream');

    const radio = getPresetById('vintage-radio').settings;
    expect(radio.highPassHz).toBeGreaterThanOrEqual(300);
    expect(radio.saturation).toBeGreaterThan(0);

    const bass = getPresetById('bass-boost').settings;
    expect(bass.bassBoostDb).toBeGreaterThanOrEqual(6);
    expect(bass.speed).toBe(1);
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
    expect(isOfficialPresetId('underwater')).toBe(true);
    expect(isOfficialPresetId('custom')).toBe(false);
    expect(isPresetId('custom')).toBe(true);
    expect(isPresetId('desconhecido')).toBe(false);
    expect(isReverbRoomType('cathedral')).toBe(true);
    expect(isReverbRoomType('arena')).toBe(false);
  });

  it('mantem preset-combinations.json identico as misturas para o backend Python (Etapa 6.6)', () => {
    const combinations = buildPresetCombinations();
    expect(combinations).toHaveLength(7 * 13);
    expect(presetCombinationsJson).toEqual(JSON.parse(JSON.stringify(combinations)));
  });

  it('mantem official-presets.json identico a OFFICIAL_PRESETS para o backend Python', () => {
    expect(officialPresetsJson).toEqual(OFFICIAL_PRESETS);
  });

  it('mantem audio-limits.json identico aos limites e regras para o app nativo (Fase 18, N2.2)', () => {
    expect(audioLimitsJson).toEqual(JSON.parse(JSON.stringify(buildAudioLimitsExport())));
  });
});
