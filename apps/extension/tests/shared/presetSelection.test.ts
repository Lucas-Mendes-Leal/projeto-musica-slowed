import { describe, expect, it } from 'vitest';
import { combinePresets, getPresetById } from '@slowcore/audio-presets';
import {
  currentAmbiences,
  getAmbienceChipState,
  selectAmbienceForCurrent,
  selectPresetKeepingAmbience,
  toggleAmbienceForCurrent,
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
    expect(selectAmbienceForCurrent(nightcore, 'phonk-drive')).toEqual(
      combinePresets('nightcore', 'phonk-drive'),
    );
    expect(selectAmbienceForCurrent(mixed, null)).toEqual(nightcore);
    expect(selectAmbienceForCurrent(getPresetById('lofi').settings, 'underwater')).toBeNull();
    expect(selectAmbienceForCurrent({ ...nightcore, enabled: false }, 'underwater')).toBeNull();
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
