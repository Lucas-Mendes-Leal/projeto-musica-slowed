import { describe, expect, it } from 'vitest';
import {
  AMBIENCE_PRESET_IDS,
  AUDIO_LIMITS,
  COMBINATION_LIMITS,
  OFFICIAL_PRESET_IDS,
  SPEED_PRESET_IDS,
  areAudioSettingsEqual,
  clampAudioSettings,
  combinePresets,
  combinedPresetLabel,
  getPresetById,
  isAmbiencePresetId,
  isSpeedPresetId,
  mixAmbienceIntoSettings,
} from '../src/index.js';

const ALL_COMBINATIONS = SPEED_PRESET_IDS.flatMap((speedId) =>
  AMBIENCE_PRESET_IDS.map((ambienceId) => [speedId, ambienceId] as const),
);

describe('grupos de velocidade e ambiente (Fase 6)', () => {
  it('separam os presets oficiais sem sobra nem repeticao (alem do Normal)', () => {
    const grouped = [...SPEED_PRESET_IDS, ...AMBIENCE_PRESET_IDS];
    expect(new Set(grouped).size).toBe(grouped.length);
    expect(new Set([...grouped, 'normal'])).toEqual(new Set(OFFICIAL_PRESET_IDS));
  });

  it('reconhece cada grupo pelos guardas de tipo', () => {
    expect(isSpeedPresetId('nightcore')).toBe(true);
    expect(isSpeedPresetId('underwater')).toBe(false);
    expect(isAmbiencePresetId('phonk-drive')).toBe(true);
    expect(isAmbiencePresetId('normal')).toBe(false);
    expect(isAmbiencePresetId(42)).toBe(false);
  });
});

describe('combinePresets', () => {
  it('sem ambiente devolve o preset de velocidade igual ao de hoje', () => {
    for (const speedId of [...SPEED_PRESET_IDS, 'normal'] as const) {
      expect(combinePresets(speedId, null)).toEqual(getPresetById(speedId).settings);
    }
  });

  it('com Normal devolve o ambiente sozinho igual ao de hoje', () => {
    for (const ambienceId of AMBIENCE_PRESET_IDS) {
      expect(combinePresets('normal', ambienceId)).toEqual(getPresetById(ambienceId).settings);
    }
  });

  it(`as ${ALL_COMBINATIONS.length} combinacoes ficam dentro dos limites seguros`, () => {
    expect(ALL_COMBINATIONS).toHaveLength(SPEED_PRESET_IDS.length * AMBIENCE_PRESET_IDS.length);
    for (const [speedId, ambienceId] of ALL_COMBINATIONS) {
      const mixed = combinePresets(speedId, ambienceId);
      const speed = getPresetById(speedId).settings;
      const ambience = getPresetById(ambienceId).settings;
      const label = `${speedId} + ${ambienceId}`;

      expect(clampAudioSettings(mixed), label).toEqual(mixed);
      expect(mixed.presetId, label).toBe(speedId);
      expect(mixed.ambienceId, label).toBe(ambienceId);
      expect(mixed.enabled, label).toBe(true);

      // velocidade e tom vêm do preset de velocidade
      expect(mixed.speed, label).toBe(speed.speed);
      expect(mixed.preservePitch, label).toBe(speed.preservePitch);
      expect(mixed.pitchSemitones, label).toBe(speed.pitchSemitones);

      // filtros: nunca menos efeito que cada lado sozinho
      expect(mixed.lowPassHz, label).toBe(Math.min(speed.lowPassHz, ambience.lowPassHz));
      expect(mixed.highPassHz, label).toBe(Math.max(speed.highPassHz, ambience.highPassHz));
      expect(mixed.saturation, label).toBe(Math.max(speed.saturation, ambience.saturation));

      // proteção: eco e graves com teto
      expect(mixed.reverbWet, label).toBeLessThanOrEqual(COMBINATION_LIMITS.maxReverbWet);
      expect(mixed.bassBoostDb, label).toBeLessThanOrEqual(COMBINATION_LIMITS.maxBassBoostDb);
      expect(mixed.bassBoostDb, label).toBeGreaterThanOrEqual(AUDIO_LIMITS.bassBoostDb.min);
      if (mixed.reverbRoom === 'none') {
        expect(mixed.reverbWet, label).toBe(0);
      }

      // timbre e 8D vêm do ambiente
      expect(mixed.midGainDb, label).toBe(ambience.midGainDb);
      expect(mixed.trebleGainDb, label).toBe(ambience.trebleGainDb);
      expect(mixed.pan8dEnabled, label).toBe(ambience.pan8dEnabled);
    }
  });

  it('Nightcore misturado mantem o anti-chiado (corte de agudos ate 16 kHz)', () => {
    for (const ambienceId of AMBIENCE_PRESET_IDS) {
      expect(combinePresets('nightcore', ambienceId).lowPassHz).toBeLessThanOrEqual(16000);
    }
  });

  it('Nightcore + Debaixo d Agua: rapido, fundo e com eco Etereo do ambiente', () => {
    const mixed = combinePresets('nightcore', 'underwater');
    expect(mixed.speed).toBe(1.28);
    expect(mixed.preservePitch).toBe(false);
    expect(mixed.lowPassHz).toBe(520);
    expect(mixed.reverbRoom).toBe('dream');
    expect(mixed.reverbWet).toBe(0.45);
  });

  it('Ultra Slowed + Phonk: um so eco, o mais forte, e grave saturado', () => {
    const mixed = combinePresets('ultra-slowed', 'phonk-drive');
    expect(mixed.speed).toBe(0.68);
    expect(mixed.reverbRoom).toBe('cathedral');
    expect(mixed.reverbWet).toBe(0.52);
    expect(mixed.bassBoostDb).toBe(6.5);
    expect(mixed.saturation).toBe(0.42);
  });

  it('Slowed + Radio Antigo: o corte de graves do radio vale', () => {
    const mixed = combinePresets('slowed-reverb', 'vintage-radio');
    expect(mixed.bassBoostDb).toBe(-5.5);
    expect(mixed.highPassHz).toBe(380);
    expect(mixed.lowPassHz).toBe(3000);
    expect(mixed.reverbRoom).toBe('hall');
  });

  it('Super Slowed + Bass Boosted respeita o teto de graves', () => {
    expect(combinePresets('super-slowed', 'bass-boost').bassBoostDb).toBe(7);
  });

  it('Sped Up + 8D liga o movimento 8D', () => {
    const mixed = combinePresets('sped-up', '8d-audio');
    expect(mixed.pan8dEnabled).toBe(true);
    expect(mixed.speed).toBe(1.15);
  });
});

describe('mixAmbienceIntoSettings', () => {
  it('mistura sobre uma base ja ajustada (ex.: modo Automatico) mantendo a velocidade dela', () => {
    const autoBase = { ...getPresetById('slowed-reverb').settings, speed: 0.8 };
    const mixed = mixAmbienceIntoSettings(autoBase, 'empty-mall');
    expect(mixed.speed).toBe(0.8);
    expect(mixed.ambienceId).toBe('empty-mall');
    expect(mixed.reverbRoom).toBe('cathedral');
  });

  it('base que nao e de velocidade volta sem mudanca', () => {
    const lofi = getPresetById('lofi').settings;
    expect(mixAmbienceIntoSettings(lofi, 'underwater')).toBe(lofi);
  });
});

describe('combinedPresetLabel', () => {
  it('junta os nomes curtos', () => {
    expect(combinedPresetLabel('nightcore', 'underwater')).toBe("Nightcore + Debaixo d'Água");
    expect(combinedPresetLabel('ultra-slowed', 'phonk-drive')).toBe('Ultra Slowed + Phonk');
    expect(combinedPresetLabel('nightcore', null)).toBe('Nightcore');
    expect(combinedPresetLabel('normal', 'empty-mall')).toBe('Shopping Vazio');
  });
});

describe('ambienceId na validacao', () => {
  it('fica so junto de um preset de velocidade e com id de ambiente valido', () => {
    const mixed = combinePresets('nightcore', 'lofi');
    expect(clampAudioSettings(mixed).ambienceId).toBe('lofi');
    // Etapa 7.7: personalizado (de Slowed/Nightcore) também guarda a marca da mistura
    expect(clampAudioSettings({ ...mixed, presetId: 'custom' }).ambienceId).toBe('lofi');
    expect(clampAudioSettings({ ...mixed, presetId: 'underwater' }).ambienceId).toBeUndefined();
    expect(
      clampAudioSettings({ ...mixed, ambienceId: 'nightcore' as never }).ambienceId,
    ).toBeUndefined();
  });

  it('configuracoes antigas sem o campo continuam iguais', () => {
    const old = getPresetById('slowed-reverb').settings;
    expect('ambienceId' in clampAudioSettings(old)).toBe(false);
    expect(areAudioSettingsEqual(old, { ...old, ambienceId: null })).toBe(true);
  });

  it('a comparacao diferencia a mistura do preset sozinho', () => {
    const base = getPresetById('nightcore').settings;
    const mixedFlag = { ...base, ambienceId: 'underwater' as const };
    expect(areAudioSettingsEqual(base, mixedFlag)).toBe(false);
  });
});

describe('texturas Fita Cassete e Chuva (Etapa 6.4)', () => {
  it('campos de textura sao opcionais, limitados e somem quando valem 0', () => {
    const base = getPresetById('cassette').settings;
    expect(base.wowFlutter).toBe(0.5);
    expect(base.tapeHiss).toBe(0.45);
    expect(getPresetById('nightcore').settings).not.toHaveProperty('wowFlutter');

    const clamped = clampAudioSettings({ ...base, wowFlutter: 7, tapeHiss: -1, rainLevel: 0 });
    expect(clamped.wowFlutter).toBe(1);
    expect(clamped).not.toHaveProperty('tapeHiss');
    expect(clamped).not.toHaveProperty('rainLevel');
  });

  it('mistura leva a textura do ambiente', () => {
    const mixed = combinePresets('slowed-reverb', 'cassette');
    expect(mixed.speed).toBe(getPresetById('slowed-reverb').settings.speed);
    expect(mixed.wowFlutter).toBe(0.5);
    expect(mixed.tapeHiss).toBe(0.45);
    expect(combinePresets('nightcore', 'rain').rainLevel).toBe(0.5);
    expect(combinePresets('slowed-reverb', 'storm').stormLevel).toBe(0.5);
    expect(combinePresets('nightcore', 'lofi')).not.toHaveProperty('rainLevel');
    expect(combinedPresetLabel('slowed-reverb', 'rain')).toBe('Slowed + Reverb + Chuva');
  });

  it('comparacao de settings enxerga a textura', () => {
    const rain = getPresetById('rain').settings;
    expect(areAudioSettingsEqual(rain, { ...rain, rainLevel: 0.6 })).toBe(false);
    expect(areAudioSettingsEqual({ ...rain, rainLevel: 0 }, { ...rain, rainLevel: undefined })).toBe(true);
  });
});
