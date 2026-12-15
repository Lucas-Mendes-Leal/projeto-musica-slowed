import { describe, expect, it, vi } from 'vitest';
import {
  AMBIENCE_PRESET_IDS,
  combineAmbiencesForBubble,
  combinePresets,
  getPresetById,
  mixAmbienceIntoCustomSettings,
  type AudioSettings,
} from '@slowcore/audio-presets';
import {
  MIX_REQUIRES_SPEED_REASON,
  buildEffectState,
  createEffectStateReporter,
} from '../../src/android/effectState.js';
import { LIMITED_EFFECTS_NOTICE } from '../../src/shared/siteSupport.js';

describe('effectState (Etapa 11.1)', () => {
  it('Normal libera os ambientes (dá para ouvir só o ambiente) com velocidade 1', () => {
    const state = buildEffectState(getPresetById('normal').settings);
    expect(state.presetId).toBe('normal');
    expect(state.enabled).toBe(false);
    expect(state.speed).toBe(1);
    expect(state.ambiences).toEqual([]);
    expect(state.effectsLimited).toBe(false);
    expect(state.blockedAmbiences).toEqual({});
  });

  it('só ambientes aparecem como Normal + os ambientes marcados', () => {
    const one = buildEffectState(getPresetById('lofi').settings);
    expect(one.presetId).toBe('normal');
    expect(one.ambiences).toEqual(['lofi']);
    expect(one.blockedAmbiences.lofi).toBeUndefined();

    const two = buildEffectState(combineAmbiencesForBubble('lofi', 'rain'));
    expect(two.presetId).toBe('normal');
    expect(two.enabled).toBe(true);
    expect(two.speed).toBe(1);
    expect(two.ambiences).toEqual(['lofi', 'rain']);
    // 2 já escolhidos: um terceiro de outro grupo fica bloqueado pelo limite
    expect(two.blockedAmbiences['concert-hall']).toMatch(/máximo de 2/i);
  });

  it('personalizado que não é de velocidade continua sem ambiente, com motivo', () => {
    const custom: AudioSettings = { ...getPresetById('lofi').settings, presetId: 'custom' };
    const state = buildEffectState(custom);
    for (const id of AMBIENCE_PRESET_IDS) {
      expect(state.blockedAmbiences[id]).toBe(MIX_REQUIRES_SPEED_REASON);
    }
  });

  it('preset de velocidade puro permite misturar qualquer ambiente', () => {
    const state = buildEffectState(getPresetById('slowed-reverb').settings);
    expect(state.presetId).toBe('slowed-reverb');
    expect(state.enabled).toBe(true);
    expect(state.speed).toBe(0.85);
    expect(state.ambiences).toEqual([]);
    expect(state.blockedAmbiences).toEqual({});
    expect(state.effectsLimited).toBe(false);
  });

  it('velocidade + 1 ambiente bloqueia apenas pares incompatíveis e libera troca no mesmo grupo', () => {
    const state = buildEffectState(combinePresets('slowed-reverb', 'underwater'));
    expect(state.ambiences).toEqual(['underwater']);
    expect(state.blockedAmbiences.rain).toMatch(/chuva/i);
    expect(state.blockedAmbiences.storm).toMatch(/tempestade/i);
    expect(state.blockedAmbiences.lofi).toBeUndefined();
    expect(state.blockedAmbiences['bass-boost']).toBeUndefined();
  });

  it('velocidade + 2 ambientes bloqueia outros grupos e libera troca dentro dos mesmos grupos', () => {
    const state = buildEffectState(combinePresets('slowed-reverb', 'bass-boost', 'rain'));
    expect(state.ambiences).toEqual(['bass-boost', 'rain']);
    expect(state.blockedAmbiences.lofi).toMatch(/Máximo de 2 ambientes/i);
    expect(state.blockedAmbiences.cassette).toMatch(/Máximo de 2 ambientes/i);
    expect(state.blockedAmbiences['phonk-drive']).toBeUndefined();
    expect(state.blockedAmbiences.storm).toBeUndefined();
  });

  it('effectsLimited (ex.: Bandcamp) desabilita ambientes com o aviso de site limitado', () => {
    const state = buildEffectState(combinePresets('nightcore', 'rain'), {
      effectsLimited: true,
    });
    expect(state.presetId).toBe('nightcore');
    expect(state.speed).toBe(1.28);
    expect(state.ambiences).toEqual([]);
    expect(state.effectsLimited).toBe(true);
    for (const id of AMBIENCE_PRESET_IDS) {
      expect(state.blockedAmbiences[id]).toBe(LIMITED_EFFECTS_NOTICE);
    }
  });

  it('reconhece ambientes misturados sobre personalizado salvo de velocidade', () => {
    const customBase: AudioSettings = {
      ...getPresetById('slowed-reverb').settings,
      presetId: 'custom',
      enabled: true,
    };
    const mixed = mixAmbienceIntoCustomSettings(customBase, 'rain');
    const state = buildEffectState(mixed, { customBase });
    expect(state.presetId).toBe('custom');
    expect(state.ambiences).toEqual(['rain']);
    expect(state.blockedAmbiences.underwater).toMatch(/debaixo d’água/i);
    expect(state.blockedAmbiences['bass-boost']).toBeUndefined();
  });

  it('reporter não repete JSON igual, envia quando muda e reenvia ao retomar', () => {
    const send = vi.fn();
    const reporter = createEffectStateReporter(send);
    const slowed = getPresetById('slowed-reverb').settings;
    const nightcore = getPresetById('nightcore').settings;

    const firstJson = reporter.report(slowed);
    reporter.report(slowed);
    expect(send).toHaveBeenCalledTimes(1);

    reporter.report(nightcore);
    expect(send).toHaveBeenCalledTimes(2);

    reporter.resend();
    expect(send).toHaveBeenCalledTimes(3);
    expect(send.mock.calls[0]?.[0]).toBe(firstJson);
    expect(JSON.parse(send.mock.calls[2]?.[0] as string).presetId).toBe('nightcore');
  });
});
