import { describe, expect, it } from 'vitest';
import { combinePresets, getPresetById } from '@slowcore/audio-presets';
import {
  selectAmbienceForCurrent,
  selectPresetKeepingAmbience,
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
