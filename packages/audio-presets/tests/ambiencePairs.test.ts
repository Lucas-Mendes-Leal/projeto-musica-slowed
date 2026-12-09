import { describe, expect, it } from 'vitest';
import bubbleRulesJson from '../schema/bubble-ambience-mixes.json';
import pairCombinationsJson from '../schema/preset-pair-combinations.json';
import {
  AMBIENCE_GROUPS,
  AMBIENCE_GROUP_ORDER,
  AMBIENCE_PRESET_IDS,
  AUDIO_LIMITS,
  BLOCKED_AMBIENCE_PAIRS,
  COMBINATION_LIMITS,
  SPEED_PRESET_IDS,
  TEXTURE_FIELDS,
  areAudioSettingsEqual,
  bubbleAmbienceLabel,
  buildBubbleAmbienceRules,
  buildPresetPairCombinations,
  canCombineAmbiences,
  clampAudioSettings,
  combineAmbiencesForBubble,
  combinePresets,
  customBaseSettings,
  combinedPresetLabel,
  getAmbienceChipStatus,
  getAmbienceGroup,
  getCustomSelectedAmbiences,
  getPresetById,
  getSelectedAmbiences,
  isSpeedCustomPreset,
  listAllowedAmbiencePairs,
  mixAmbienceIntoCustomSettings,
  mixAmbienceIntoSettings,
  orderAmbiences,
  stripAmbienceTags,
  toggleCustomAmbience,
  toggleAmbienceSelection,
  type AudioSettings,
} from '../src/index.js';

const PAIRS = listAllowedAmbiencePairs();

describe('grupos de ambiente (Fase 7)', () => {
  it('coloca cada um dos 12 ambientes em exatamente um grupo', () => {
    const grouped = AMBIENCE_GROUP_ORDER.flatMap((group) => [...AMBIENCE_GROUPS[group]]);
    expect([...grouped].sort()).toEqual([...AMBIENCE_PRESET_IDS].sort());
    expect(getAmbienceGroup('bass-boost')).toBe('bass');
    expect(getAmbienceGroup('cassette')).toBe('tape');
    expect(getAmbienceGroup('storm')).toBe('rain');
  });

  it('libera 51 pares: 66 - 11 do mesmo grupo - 4 bloqueados', () => {
    expect(PAIRS).toHaveLength(51);
    expect(BLOCKED_AMBIENCE_PAIRS).toHaveLength(4);
  });

  it('recusa o mesmo ambiente, o mesmo grupo e os pares bloqueados, com motivo', () => {
    expect(canCombineAmbiences('rain', 'rain').ok).toBe(false);
    const sameGroup = canCombineAmbiences('rain', 'storm');
    expect(sameGroup.ok).toBe(false);
    expect(!sameGroup.ok && sameGroup.reason).toContain('mesmo grupo');
    for (const [a, b] of [
      ['vintage-radio', 'bass-boost'],
      ['phonk-drive', 'vintage-radio'],
      ['underwater', 'rain'],
      ['storm', 'underwater'],
      ['lofi', 'muffled'],
      ['bass-boost', 'phonk-drive'],
      ['empty-mall', '8d-audio'],
    ] as const) {
      const result = canCombineAmbiences(a, b);
      expect(result.ok, `${a} + ${b}`).toBe(false);
      expect(!result.ok && result.reason.length > 0).toBe(true);
    }
    expect(canCombineAmbiences('bass-boost', 'rain').ok).toBe(true);
    expect(canCombineAmbiences('muffled', 'rain').ok).toBe(true);
    expect(canCombineAmbiences('cassette', 'rain').ok).toBe(true);
  });

  it('ordena os pares pela ordem fixa dos grupos', () => {
    expect(orderAmbiences('rain', 'bass-boost')).toEqual(['bass-boost', 'rain']);
    expect(orderAmbiences('8d-audio', 'lofi')).toEqual(['lofi', '8d-audio']);
    for (const [a, b] of PAIRS) {
      expect(orderAmbiences(b, a)).toEqual([a, b]);
    }
  });
});

describe('combinePresets com 2 ambientes', () => {
  it('a ordem dos cliques não muda o resultado', () => {
    for (const speedId of SPEED_PRESET_IDS) {
      for (const [a, b] of PAIRS) {
        expect(combinePresets(speedId, b, a), `${speedId} ${b}+${a}`).toEqual(
          combinePresets(speedId, a, b),
        );
        expect(combinedPresetLabel(speedId, b, a)).toBe(combinedPresetLabel(speedId, a, b));
      }
    }
  });

  it('segundo ambiente ausente, inválido ou bloqueado = mistura de 1 ambiente de hoje', () => {
    for (const speedId of SPEED_PRESET_IDS) {
      for (const ambienceId of AMBIENCE_PRESET_IDS) {
        const single = combinePresets(speedId, ambienceId);
        expect(combinePresets(speedId, ambienceId, null)).toEqual(single);
        expect(combinePresets(speedId, ambienceId, ambienceId)).toEqual(single);
        expect('secondAmbienceId' in single).toBe(false);
      }
    }
    expect(combinePresets('slowed-reverb', 'vintage-radio', 'bass-boost')).toEqual(
      combinePresets('slowed-reverb', 'vintage-radio'),
    );
    expect(combinePresets('nightcore', 'rain', 'storm')).toEqual(combinePresets('nightcore', 'rain'));
  });

  it('respeita velocidade, tetos, anti-chiado e limites em todas as 306 misturas', () => {
    for (const speedId of SPEED_PRESET_IDS) {
      const speed = getPresetById(speedId).settings;
      for (const [a, b] of PAIRS) {
        const label = `${speedId} + ${a} + ${b}`;
        const mixed = combinePresets(speedId, a, b);
        const sources = [speed, getPresetById(a).settings, getPresetById(b).settings];
        expect(mixed.presetId, label).toBe(speedId);
        expect(mixed.ambienceId, label).toBe(a);
        expect(mixed.secondAmbienceId, label).toBe(b);
        expect(mixed.speed, label).toBe(speed.speed);
        expect(mixed.pitchSemitones, label).toBe(speed.pitchSemitones);
        expect(mixed.reverbWet, label).toBeLessThanOrEqual(COMBINATION_LIMITS.maxReverbWet);
        expect(mixed.bassBoostDb, label).toBeLessThanOrEqual(COMBINATION_LIMITS.maxBassBoostDb);
        expect(mixed.saturation, label).toBeLessThanOrEqual(COMBINATION_LIMITS.maxSaturation);
        expect(mixed.lowPassHz, label).toBe(Math.min(...sources.map((s) => s.lowPassHz)));
        expect(mixed.highPassHz, label).toBe(Math.max(...sources.map((s) => s.highPassHz)));
        expect(mixed.pan8dEnabled, label).toBe(sources.some((s) => s.pan8dEnabled));
        for (const field of TEXTURE_FIELDS) {
          const expected = Math.max(0, ...sources.map((s) => s[field] ?? 0));
          expect(mixed[field] ?? 0, `${label} ${field}`).toBe(expected);
        }
        // Continua dentro dos limites gerais e sobrevive à validação sem mudar
        expect(clampAudioSettings(mixed), label).toEqual(mixed);
        expect(mixed.bassBoostDb).toBeGreaterThanOrEqual(AUDIO_LIMITS.bassBoostDb.min);
      }
    }
  });

  it('médios e agudos vêm do ambiente de Timbre quando houver', () => {
    const mixed = combinePresets('slowed-reverb', 'rain', 'lofi');
    const lofi = getPresetById('lofi').settings;
    expect(mixed.midGainDb).toBe(lofi.midGainDb);
    expect(mixed.trebleGainDb).toBe(lofi.trebleGainDb);
  });

  it('junta as texturas: Fita Cassete + Chuva tocam juntas', () => {
    const mixed = combinePresets('slowed-reverb', 'cassette', 'rain');
    expect(mixed.wowFlutter).toBeGreaterThan(0);
    expect(mixed.tapeHiss).toBeGreaterThan(0);
    expect(mixed.rainLevel).toBeGreaterThan(0);
  });

  it('exemplo do usuário: Slowed + Bass Boosted + Chuva', () => {
    const mixed = combinePresets('slowed-reverb', 'rain', 'bass-boost');
    expect(combinedPresetLabel('slowed-reverb', 'rain', 'bass-boost')).toBe(
      'Slowed + Reverb + Bass Boosted + Chuva',
    );
    expect(mixed.reverbRoom).toBe('hall');
    expect(mixed.bassBoostDb).toBe(7);
    expect(mixed.rainLevel).toBe(getPresetById('rain').settings.rainLevel);
  });

  it('Normal + 2 ambientes continua devolvendo o primeiro ambiente sozinho', () => {
    expect(combinePresets('normal', 'lofi', 'rain')).toEqual(getPresetById('lofi').settings);
  });

  it('modo Automático: mistura dupla sobre configurações já ajustadas pelo BPM', () => {
    const auto = { ...getPresetById('super-slowed').settings, speed: 0.8 };
    const mixed = mixAmbienceIntoSettings(auto, 'rain', 'bass-boost');
    expect(mixed.speed).toBe(0.8);
    expect(mixed.ambienceId).toBe('bass-boost');
    expect(mixed.secondAmbienceId).toBe('rain');
  });

  it('mantem preset-pair-combinations.json identico para o backend Python (Etapa 7.0)', () => {
    const entries = buildPresetPairCombinations();
    expect(entries).toHaveLength(6 * 51);
    expect(pairCombinationsJson).toEqual(JSON.parse(JSON.stringify(entries)));
  });
});

describe('secondAmbienceId na validação', () => {
  const base = combinePresets('slowed-reverb', 'bass-boost', 'rain');

  it('guarda o par liberado e reordena pela ordem fixa', () => {
    const swapped = clampAudioSettings({ ...base, ambienceId: 'rain', secondAmbienceId: 'bass-boost' });
    expect(swapped.ambienceId).toBe('bass-boost');
    expect(swapped.secondAmbienceId).toBe('rain');
  });

  it('descarta o segundo sem o primeiro, do mesmo grupo, bloqueado ou sem preset de velocidade', () => {
    expect('secondAmbienceId' in clampAudioSettings({ ...base, ambienceId: null })).toBe(false);
    expect(clampAudioSettings({ ...base, secondAmbienceId: 'phonk-drive' }).secondAmbienceId).toBeUndefined();
    expect(
      clampAudioSettings({ ...base, ambienceId: 'vintage-radio', secondAmbienceId: 'bass-boost' })
        .secondAmbienceId,
    ).toBeUndefined();
    expect(clampAudioSettings({ ...base, presetId: 'custom' }).secondAmbienceId).toBe('rain');
    expect(clampAudioSettings({ ...base, presetId: 'lofi' }).secondAmbienceId).toBeUndefined();
    expect(clampAudioSettings({ ...base, secondAmbienceId: 'nightcore' as never }).secondAmbienceId).toBeUndefined();
  });

  it('dados antigos (sem o campo) continuam válidos e iguais', () => {
    const single = combinePresets('slowed-reverb', 'rain');
    expect('secondAmbienceId' in clampAudioSettings(single)).toBe(false);
    expect(areAudioSettingsEqual(single, { ...single, secondAmbienceId: null })).toBe(true);
    expect(areAudioSettingsEqual(base, { ...base, secondAmbienceId: 'storm' })).toBe(false);
  });
});

describe('regra unica de toque nos chips (Etapa 7.6)', () => {
  it('liga, troca no mesmo grupo, desliga e recusa com motivo', () => {
    expect(toggleAmbienceSelection([], 'rain')).toEqual({ ok: true, ids: ['rain'] });
    expect(toggleAmbienceSelection(['rain'], 'bass-boost')).toEqual({
      ok: true,
      ids: ['bass-boost', 'rain'],
    });
    expect(toggleAmbienceSelection(['bass-boost', 'rain'], 'storm')).toEqual({
      ok: true,
      ids: ['bass-boost', 'storm'],
    });
    expect(toggleAmbienceSelection(['bass-boost', 'rain'], 'rain')).toEqual({
      ok: true,
      ids: ['bass-boost'],
    });
    const blocked = toggleAmbienceSelection(['vintage-radio'], 'phonk-drive');
    expect(blocked.ok).toBe(false);
    const full = toggleAmbienceSelection(['bass-boost', 'rain'], 'lofi');
    expect(!full.ok && full.reason).toContain('Máximo de 2');
    expect(getAmbienceChipStatus(['bass-boost', 'rain'], 'lofi').disabled).toBe(true);
    expect(getAmbienceChipStatus(['bass-boost', 'rain'], 'rain').active).toBe(true);
  });

  it('getSelectedAmbiences le os ambientes das configuracoes', () => {
    expect(getSelectedAmbiences(combinePresets('slowed-reverb', 'rain', 'bass-boost'))).toEqual([
      'bass-boost',
      'rain',
    ]);
    expect(getSelectedAmbiences(getPresetById('lofi').settings)).toEqual([]);
  });
});

describe('personalizado de velocidade + ambiente (Etapa 7.7)', () => {
  const meuSlowed: AudioSettings = {
    ...getPresetById('slowed-reverb').settings,
    presetId: 'custom',
    speed: 0.8,
    reverbWet: 0.3,
  };

  it('mistura com as mesmas regras e continua personalizado, com a velocidade dele', () => {
    const mixed = mixAmbienceIntoCustomSettings(meuSlowed, 'rain', 'bass-boost');
    expect(mixed.presetId).toBe('custom');
    expect(mixed.speed).toBe(0.8);
    expect(mixed.ambienceId).toBe('bass-boost');
    expect(mixed.secondAmbienceId).toBe('rain');
    expect(mixed.bassBoostDb).toBe(7);
    expect(mixed.rainLevel).toBe(getPresetById('rain').settings.rainLevel);
    // mesmas regras do preset oficial, mudando so a base
    const official = mixAmbienceIntoSettings(
      { ...meuSlowed, presetId: 'slowed-reverb' },
      'rain',
      'bass-boost',
    );
    expect({ ...mixed, presetId: 'slowed-reverb' }).toEqual(official);
    expect(clampAudioSettings(mixed)).toEqual(mixed);
  });

  it('ignora marcas antigas da base e tira as marcas sem mudar o som', () => {
    const tagged = { ...meuSlowed, ambienceId: 'lofi' as const };
    expect(mixAmbienceIntoCustomSettings(tagged, 'rain')).toEqual(
      mixAmbienceIntoCustomSettings(meuSlowed, 'rain'),
    );
    const stripped = stripAmbienceTags(mixAmbienceIntoCustomSettings(meuSlowed, 'rain'));
    expect('ambienceId' in stripped).toBe(false);
    expect(stripped.rainLevel).toBeGreaterThan(0);
  });

  it('so personalizado de Slowed ou Nightcore recebe ambiente', () => {
    expect(isSpeedCustomPreset({ family: 'slowed', settings: meuSlowed })).toBe(true);
    expect(isSpeedCustomPreset({ family: 'nightcore', settings: meuSlowed })).toBe(true);
    expect(isSpeedCustomPreset({ family: 'atmospheric', settings: meuSlowed })).toBe(false);
    // sem familia salva, decide pela velocidade
    expect(isSpeedCustomPreset({ settings: { ...meuSlowed, speed: 1 } })).toBe(false);
    expect(isSpeedCustomPreset({ settings: meuSlowed })).toBe(true);
  });
});

describe('chips com personalizado de velocidade ativo (Etapa 7.7)', () => {
  const base: AudioSettings = {
    ...getPresetById('nightcore').settings,
    presetId: 'custom',
    speed: 1.2,
    trebleGainDb: 2,
  };

  it('liga, soma o segundo e Nenhum volta exatamente ao personalizado', () => {
    const pure = customBaseSettings(base);
    expect(getCustomSelectedAmbiences(pure, base)).toEqual([]);
    const withRain = toggleCustomAmbience(pure, base, 'rain')!;
    expect(getCustomSelectedAmbiences(withRain, base)).toEqual(['rain']);
    const both = toggleCustomAmbience(withRain, base, 'lofi')!;
    expect(both.ambienceId).toBe('lofi');
    expect(both.secondAmbienceId).toBe('rain');
    expect(both.speed).toBe(1.2);
    expect(toggleCustomAmbience(both, base, 'cassette')).toBeNull();
    expect(toggleCustomAmbience(both, base, null)).toEqual(pure);
    const back = toggleCustomAmbience(toggleCustomAmbience(both, base, 'lofi')!, base, 'rain')!;
    expect(back).toEqual(pure);
  });

  it('personalizado mexido a mao nao aceita chips', () => {
    const tweaked = { ...toggleCustomAmbience(customBaseSettings(base), base, 'rain')!, speed: 1.1 };
    expect(getCustomSelectedAmbiences(tweaked, base)).toBeNull();
    expect(toggleCustomAmbience(tweaked, base, 'lofi')).toBeNull();
    expect(getCustomSelectedAmbiences(getPresetById('nightcore').settings, base)).toBeNull();
  });
});

describe('Bolha com ate 2 ambientes sobre Normal (Etapa 8.0)', () => {
  it('1 ambiente fica igual ao de hoje e 2 seguem as regras sem velocidade', () => {
    expect(combineAmbiencesForBubble('underwater')).toEqual(getPresetById('underwater').settings);
    const mix = combineAmbiencesForBubble('rain', 'bass-boost');
    expect(mix.speed).toBe(1);
    expect(mix.pitchSemitones).toBe(0);
    expect(mix.bassBoostDb).toBe(7);
    expect(mix.ambienceId).toBe('bass-boost');
    expect(mix.secondAmbienceId).toBe('rain');
    expect(bubbleAmbienceLabel('rain', 'bass-boost')).toBe('Bass Boosted + Chuva');
    // par bloqueado fica so com o primeiro
    expect(combineAmbiencesForBubble('vintage-radio', 'bass-boost')).toEqual(
      getPresetById('vintage-radio').settings,
    );
  });

  it('mantem bubble-ambience-mixes.json identico para o Kotlin da Bolha', () => {
    const rules = buildBubbleAmbienceRules();
    expect(rules.pairs).toHaveLength(66);
    expect(rules.pairs.filter((p) => p.ok)).toHaveLength(51);
    expect(rules.mixes).toHaveLength(12 + 51);
    expect(rules.toggles).toHaveLength((1 + 12 + 51) * 12);
    expect(bubbleRulesJson).toEqual(JSON.parse(JSON.stringify(rules)));
  });
});
