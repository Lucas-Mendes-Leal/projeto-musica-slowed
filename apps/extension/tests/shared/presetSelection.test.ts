import { describe, expect, it } from 'vitest';
import { combineAmbiencesForBubble, combinePresets, getPresetById } from '@slowcore/audio-presets';
import {
  canMixAmbiences,
  currentAmbiences,
  getAmbienceChipState,
  mixBaseForCustom,
  mixLabelForCurrent,
  ambiencesWithoutSpeed,
  selectPresetForBubble,
  selectPresetKeepingAmbience,
  toggleAmbienceForCurrent,
  toggleAmbienceWithoutSpeed,
} from '../../src/shared/presetSelection';

describe('selecao de presets com mistura (Fase 6)', () => {
  const mixed = combinePresets('nightcore', 'underwater');

  it('trocar de velocidade mantem o ambiente', () => {
    expect(selectPresetKeepingAmbience(mixed, 'slowed-reverb')).toEqual(
      combinePresets('slowed-reverb', 'underwater'),
    );
  });

  it('ambiente ou Normal na grade entram sozinhos', () => {
    expect(selectPresetKeepingAmbience(mixed, 'lofi')).toEqual(getPresetById('lofi').settings);
    expect(selectPresetKeepingAmbience(mixed, 'normal')).toEqual(
      getPresetById('normal').settings,
    );
  });

  it('mistura desligada nao e herdada', () => {
    expect(selectPresetKeepingAmbience({ ...mixed, enabled: false }, 'sped-up')).toEqual(
      getPresetById('sped-up').settings,
    );
  });

  it('chip de ambiente so vale com preset de velocidade ligado', () => {
    const nightcore = getPresetById('nightcore').settings;
    expect(toggleAmbienceForCurrent(nightcore, 'phonk-drive')).toEqual(
      combinePresets('nightcore', 'phonk-drive'),
    );
    expect(toggleAmbienceForCurrent(mixed, null)).toEqual(nightcore);
    expect(toggleAmbienceForCurrent(getPresetById('lofi').settings, 'underwater')).toBeNull();
    expect(toggleAmbienceForCurrent({ ...nightcore, enabled: false }, 'underwater')).toBeNull();
  });
});

describe('mistura de ate 2 ambientes (Fase 7)', () => {
  const slowed = getPresetById('slowed-reverb').settings;
  const bassRain = combinePresets('slowed-reverb', 'bass-boost', 'rain');

  it('soma o segundo ambiente e guarda na ordem fixa dos grupos', () => {
    const withRain = toggleAmbienceForCurrent(slowed, 'rain')!;
    expect(withRain).toEqual(combinePresets('slowed-reverb', 'rain'));
    const both = toggleAmbienceForCurrent(withRain, 'bass-boost')!;
    expect(both).toEqual(bassRain);
    expect(both.ambienceId).toBe('bass-boost');
    expect(both.secondAmbienceId).toBe('rain');
    expect(currentAmbiences(both)).toEqual(['bass-boost', 'rain']);
  });

  it('tocar de novo desmarca e Nenhum limpa os dois', () => {
    expect(toggleAmbienceForCurrent(bassRain, 'bass-boost')).toEqual(
      combinePresets('slowed-reverb', 'rain'),
    );
    expect(toggleAmbienceForCurrent(bassRain, 'rain')).toEqual(
      combinePresets('slowed-reverb', 'bass-boost'),
    );
    expect(toggleAmbienceForCurrent(bassRain, null)).toEqual(slowed);
  });

  it('ambiente do mesmo grupo troca pelo escolhido', () => {
    expect(toggleAmbienceForCurrent(bassRain, 'storm')).toEqual(
      combinePresets('slowed-reverb', 'bass-boost', 'storm'),
    );
    expect(toggleAmbienceForCurrent(bassRain, 'phonk-drive')).toEqual(
      combinePresets('slowed-reverb', 'phonk-drive', 'rain'),
    );
  });

  it('chip bloqueado fica apagado com o motivo e nao muda nada', () => {
    const radio = combinePresets('slowed-reverb', 'vintage-radio');
    const bass = getAmbienceChipState(radio, 'bass-boost');
    expect(bass).toMatchObject({ active: false, disabled: true });
    expect(bass.reason).toContain('Rádio Antigo');
    expect(toggleAmbienceForCurrent(radio, 'bass-boost')).toBeNull();
    // do mesmo grupo continua liberado (troca)
    expect(getAmbienceChipState(radio, 'lofi').disabled).toBe(false);
  });

  it('com 2 escolhidos, um terceiro de outro grupo fica apagado', () => {
    const lofi = getAmbienceChipState(bassRain, 'cassette');
    expect(lofi.disabled).toBe(true);
    expect(lofi.reason).toContain('Máximo de 2');
    expect(toggleAmbienceForCurrent(bassRain, 'cassette')).toBeNull();
    expect(getAmbienceChipState(bassRain, 'rain')).toEqual({
      active: true,
      disabled: false,
      reason: null,
    });
  });

  it('trocar de velocidade mantem os dois ambientes', () => {
    expect(selectPresetKeepingAmbience(bassRain, 'nightcore')).toEqual(
      combinePresets('nightcore', 'bass-boost', 'rain'),
    );
  });
});

describe('personalizado de velocidade na fileira (Etapa 7.7)', () => {
  const preset = {
    id: 'p1',
    name: 'Meu Nightcore',
    family: 'nightcore' as const,
    createdAt: '2026-12-09T10:00:00.000Z',
    settings: { ...getPresetById('nightcore').settings, presetId: 'custom' as const, speed: 1.2 },
  };

  it('so vale com o personalizado ativo e intacto', () => {
    const pure = { ...preset.settings, enabled: true };
    const base = mixBaseForCustom(pure, preset);
    expect(base).not.toBeNull();
    expect(canMixAmbiences(pure, base)).toBe(true);
    expect(canMixAmbiences(pure, null)).toBe(false);
    const mixed = toggleAmbienceForCurrent(pure, 'underwater', base)!;
    expect(mixLabelForCurrent(mixed, preset.name, base)).toBe("Meu Nightcore + Debaixo d'Água");
    expect(getAmbienceChipState(mixed, 'rain', base).disabled).toBe(true);
    expect(toggleAmbienceForCurrent(mixed, null, base)).toEqual(pure);
    // mexido a mão: some a base
    expect(mixBaseForCustom({ ...mixed, speed: 1.1 }, preset)).toBeNull();
    expect(mixBaseForCustom(pure, { ...preset, family: 'atmospheric' })).toBeNull();
  });
});

describe('Bolha da música do app: ambiente com ou sem velocidade', () => {
  const normal = getPresetById('normal').settings;

  it('só 1 ambiente, a partir do Normal', () => {
    const next = toggleAmbienceWithoutSpeed(normal, 'lofi');
    expect(next).toEqual(combineAmbiencesForBubble('lofi'));
    expect(ambiencesWithoutSpeed(next!)).toEqual(['lofi']);
  });

  it('2 ambientes sem velocidade, e tirar volta para 1 e depois para Normal', () => {
    const one = toggleAmbienceWithoutSpeed(normal, 'lofi')!;
    const two = toggleAmbienceWithoutSpeed(one, 'rain')!;
    expect(two).toEqual(combineAmbiencesForBubble('lofi', 'rain'));
    expect(two.speed).toBe(1);
    expect(ambiencesWithoutSpeed(two)).toEqual(['lofi', 'rain']);
    expect(toggleAmbienceWithoutSpeed(two, 'lofi')).toEqual(combineAmbiencesForBubble('rain'));
    expect(toggleAmbienceWithoutSpeed(combineAmbiencesForBubble('rain'), 'rain')).toEqual(normal);
  });

  it('respeita o limite de 2 e os pares que não combinam', () => {
    const two = combineAmbiencesForBubble('lofi', 'rain');
    expect(toggleAmbienceWithoutSpeed(two, 'concert-hall')).toBeNull();
    const underwater = combineAmbiencesForBubble('underwater');
    expect(toggleAmbienceWithoutSpeed(underwater, 'rain')).toBeNull();
  });

  it('com velocidade não mexe: vale a regra de sempre', () => {
    expect(toggleAmbienceWithoutSpeed(getPresetById('nightcore').settings, 'lofi')).toBeNull();
  });

  it('velocidade sobre só ambientes mistura os dois (1 ou 2 ambientes)', () => {
    expect(selectPresetForBubble(combineAmbiencesForBubble('lofi'), 'slowed-reverb')).toEqual(
      combinePresets('slowed-reverb', 'lofi'),
    );
    expect(
      selectPresetForBubble(combineAmbiencesForBubble('lofi', 'rain'), 'nightcore'),
    ).toEqual(combinePresets('nightcore', 'lofi', 'rain'));
  });

  it('Normal sobre velocidade + ambiente fica só com o ambiente', () => {
    expect(
      selectPresetForBubble(combinePresets('slowed-reverb', 'lofi', 'rain'), 'normal'),
    ).toEqual(combineAmbiencesForBubble('lofi', 'rain'));
  });

  it('sem ambiente, ou trocando de velocidade, devolve null (regra de sempre)', () => {
    expect(selectPresetForBubble(normal, 'nightcore')).toBeNull();
    expect(selectPresetForBubble(getPresetById('slowed-reverb').settings, 'normal')).toBeNull();
    expect(
      selectPresetForBubble(combinePresets('slowed-reverb', 'rain'), 'nightcore'),
    ).toBeNull();
  });
});
