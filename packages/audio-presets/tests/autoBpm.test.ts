import { describe, expect, it } from 'vitest';
import { buildAutoBpmCases } from './autoBpmCases.js';
import { buildClampCases } from './clampCases.js';
import { buildCustomMixCases } from './customMixCases.js';
import { buildPresetFileCases } from './presetFileCases.js';
import {
  AUDIO_LIMITS,
  DEFAULT_AUDIO_SETTINGS,
  clampAudioSettings,
  computeAutoSettings,
} from '../src/index.js';

describe('clampAudioSettings', () => {
  it('limita valores abaixo e acima dos limites seguros', () => {
    const result = clampAudioSettings({
      presetId: 'nightcore',
      enabled: true,
      speed: 2.8,
      pitchSemitones: -20,
      reverbRoom: 'hall',
      reverbWet: 1.5,
      bassBoostDb: 25,
      midGainDb: -12,
      trebleGainDb: 18,
      highPassHz: 5000,
      lowPassHz: 100,
      saturation: 2.5,
      pan8dEnabled: true,
      pan8dRateHz: 2.0,
    });

    expect(result.speed).toBe(AUDIO_LIMITS.speed.max);
    expect(result.pitchSemitones).toBe(AUDIO_LIMITS.pitchSemitones.min);
    expect(result.reverbWet).toBe(AUDIO_LIMITS.reverbWet.max);
    expect(result.bassBoostDb).toBe(AUDIO_LIMITS.bassBoostDb.max);
    expect(result.midGainDb).toBe(AUDIO_LIMITS.midGainDb.min);
    expect(result.trebleGainDb).toBe(AUDIO_LIMITS.trebleGainDb.max);
    expect(result.highPassHz).toBe(AUDIO_LIMITS.highPassHz.max);
    expect(result.lowPassHz).toBe(AUDIO_LIMITS.lowPassHz.min);
    expect(result.saturation).toBe(AUDIO_LIMITS.saturation.max);
    expect(result.pan8dRateHz).toBe(AUDIO_LIMITS.pan8dRateHz.max);
  });

  it('trata NaN e Infinity com fallback seguro e zera reverbWet quando reverbRoom e none', () => {
    const result = clampAudioSettings({
      speed: Number.NaN,
      reverbRoom: 'none',
      reverbWet: 0.65,
      bassBoostDb: Number.POSITIVE_INFINITY,
      highPassHz: Number.NaN,
      lowPassHz: Number.NEGATIVE_INFINITY,
      saturation: Number.POSITIVE_INFINITY,
    });

    expect(result.speed).toBe(DEFAULT_AUDIO_SETTINGS.speed);
    expect(result.reverbRoom).toBe('none');
    expect(result.reverbWet).toBe(0);
    expect(result.bassBoostDb).toBe(DEFAULT_AUDIO_SETTINGS.bassBoostDb);
    expect(result.highPassHz).toBe(DEFAULT_AUDIO_SETTINGS.highPassHz);
    expect(result.lowPassHz).toBe(DEFAULT_AUDIO_SETTINGS.lowPassHz);
    expect(result.saturation).toBe(DEFAULT_AUDIO_SETTINGS.saturation);
  });

  it('usa defaults seguros quando presetId ou reverbRoom invalidos chegam em runtime', () => {
    const result = clampAudioSettings({
      presetId: 'invalido' as never,
      reverbRoom: 'estadio' as never,
      reverbWet: 0.4,
    });

    expect(result.presetId).toBe('normal');
    expect(result.reverbRoom).toBe('none');
    expect(result.reverbWet).toBe(0);
  });
});

describe('computeAutoSettings', () => {
  it('faz fallback seguro quando BPM e nulo, NaN ou fora de [40, 240]', () => {
    for (const invalidBpm of [null, Number.NaN, 25, 290]) {
      const rec = computeAutoSettings('slowed-reverb', invalidBpm);
      expect(rec.detectedBpm).toBeNull();
      expect(rec.recommendedSpeed).toBe(0.85);
      expect(rec.settings.speed).toBe(0.85);
      expect(rec.clamped).toBe(false);
      expect(rec.explanation).toContain('0.85x');
    }
  });

  it('mantem nightcore monotônico por BPM, nunca passa de 1.35x e aplica filtro anti-chiado', () => {
    const slowTrack = computeAutoSettings('nightcore', 80);
    const midTrack = computeAutoSettings('nightcore', 115);
    const fastTrack = computeAutoSettings('nightcore', 150);

    expect(slowTrack.recommendedSpeed).toBeGreaterThan(midTrack.recommendedSpeed);
    expect(midTrack.recommendedSpeed).toBeGreaterThan(fastTrack.recommendedSpeed);

    expect(slowTrack.recommendedSpeed).toBeLessThanOrEqual(1.35);
    expect(slowTrack.clamped).toBe(true);
    expect(midTrack.clamped).toBe(false);
    expect(fastTrack.clamped).toBe(true);

    expect(slowTrack.settings.lowPassHz).toBeGreaterThanOrEqual(15000);
    expect(slowTrack.settings.lowPassHz).toBeLessThanOrEqual(17000);
    expect(slowTrack.explanation).toContain('anti-chiado');
  });

  it('calibra sped-up de forma monotônica entre músicas lentas e rápidas', () => {
    const slowTrack = computeAutoSettings('sped-up', 80);
    const midTrack = computeAutoSettings('sped-up', 118);
    const fastTrack = computeAutoSettings('sped-up', 155);

    expect(slowTrack.recommendedSpeed).toBeGreaterThan(midTrack.recommendedSpeed);
    expect(midTrack.recommendedSpeed).toBeGreaterThan(fastTrack.recommendedSpeed);
    expect(slowTrack.settings.lowPassHz).toBeLessThanOrEqual(17500);
  });

  it('desacelera menos musicas lentas e modera reverb em slowed-reverb', () => {
    const slowTrack = computeAutoSettings('slowed-reverb', 70);
    const midTrack = computeAutoSettings('slowed-reverb', 110);
    const fastTrack = computeAutoSettings('slowed-reverb', 145);

    expect(slowTrack.recommendedSpeed).toBeGreaterThan(midTrack.recommendedSpeed);
    expect(midTrack.recommendedSpeed).toBeGreaterThan(fastTrack.recommendedSpeed);
    expect(slowTrack.settings.reverbWet).toBeLessThan(0.36);
    expect(slowTrack.settings.reverbWet).toBe(0.32);
    expect(slowTrack.explanation).toContain('Eco Salão moderado');
  });

  it('mantem comportamento monotônico para super-slowed, ultra-slowed, daycore e lofi', () => {
    for (const presetId of ['super-slowed', 'ultra-slowed', 'daycore', 'lofi'] as const) {
      const slow = computeAutoSettings(presetId, 75);
      const fast = computeAutoSettings(presetId, 145);
      expect(slow.recommendedSpeed).toBeGreaterThan(fast.recommendedSpeed);
      expect(slow.targetBpm).toBe(Math.round(75 * slow.recommendedSpeed));
      expect(fast.targetBpm).toBe(Math.round(145 * fast.recommendedSpeed));
    }

    const daycore = computeAutoSettings('daycore', 100);
    expect(daycore.settings.reverbRoom).toBe('none');
    expect(daycore.explanation).toContain('sem eco');
  });

  it('preserva configuracoes e gera explicacoes claras em presets estaticos', () => {
    const normal = computeAutoSettings('normal', 120);
    expect(normal.recommendedSpeed).toBe(1);
    expect(normal.settings.enabled).toBe(false);
    expect(normal.targetBpm).toBe(120);

    const audio8d = computeAutoSettings('8d-audio', 128);
    expect(audio8d.recommendedSpeed).toBe(1);
    expect(audio8d.settings.pan8dEnabled).toBe(true);
    expect(audio8d.settings.reverbRoom).toBe('dream');

    expect(computeAutoSettings('muffled', 120).explanation).toContain('Quarto ao Lado');
    expect(computeAutoSettings('underwater', 120).explanation).toContain("Debaixo d'Água");
    expect(computeAutoSettings('vintage-radio', 120).explanation).toContain('Rádio Antigo');
    expect(computeAutoSettings('bass-boost', 120).explanation).toContain('Bass Boosted');
  });

  it('adapta calibracao para subgrave intenso, lama em 150-350 Hz e sibilancia em nightcore', () => {
    const baseSlowed = computeAutoSettings('slowed-reverb', 100);
    const heavySub = computeAutoSettings('slowed-reverb', 100, {
      subBassPct: 68,
      muddinessPct: 12,
      sibilancePct: 0.3,
      brightnessHz: 1800,
    });
    expect(heavySub.settings.bassBoostDb).toBeLessThan(baseSlowed.settings.bassBoostDb);
    expect(heavySub.settings.highPassHz).toBeGreaterThanOrEqual(30);
    expect(heavySub.explanation).toContain('Subgrave intenso');

    const muddy = computeAutoSettings('ultra-slowed', 105, {
      subBassPct: 28,
      muddinessPct: 30,
      sibilancePct: 0.4,
      brightnessHz: 1700,
    });
    expect(muddy.settings.reverbWet).toBeLessThan(
      computeAutoSettings('ultra-slowed', 105).settings.reverbWet,
    );
    expect(muddy.settings.midGainDb).toBeLessThan(0);
    expect(muddy.explanation).toContain('médios-graves suavizados');

    const brightNightcore = computeAutoSettings('nightcore', 100, {
      subBassPct: 20,
      muddinessPct: 10,
      sibilancePct: 1.8,
      brightnessHz: 3400,
    });
    expect(brightNightcore.settings.lowPassHz).toBeLessThanOrEqual(15500);
    expect(brightNightcore.explanation).toContain('sibilância');
  });
});

describe('casos do modo Automático para o app nativo (Fase 18, N4.10b)', () => {
  it('mantem auto-bpm-cases.json identico ao codigo (para regravar: npx vitest run -u)', async () => {
    const lines = buildAutoBpmCases().map((c) => JSON.stringify(c));
    await expect(`[\n${lines.join(',\n')}\n]\n`).toMatchFileSnapshot(
      '../schema/auto-bpm-cases.json',
    );
  });
});

describe('casos de limite dos ajustes para o app nativo (Fase 18, N5.3b)', () => {
  it('mantem audio-clamp-cases.json identico ao codigo (para regravar: npx vitest run -u)', async () => {
    const lines = buildClampCases().map((c) => JSON.stringify(c));
    await expect(`[\n${lines.join(',\n')}\n]\n`).toMatchFileSnapshot(
      '../schema/audio-clamp-cases.json',
    );
  });

  it('mantem custom-mix-cases.json identico ao codigo (N5.3c)', async () => {
    const lines = buildCustomMixCases().map((c) => JSON.stringify(c));
    await expect(`[\n${lines.join(',\n')}\n]\n`).toMatchFileSnapshot(
      '../schema/custom-mix-cases.json',
    );
  });

  it('mantem preset-file-cases.json identico ao codigo (N5.3d)', async () => {
    const lines = buildPresetFileCases().map((c) => JSON.stringify(c));
    await expect(`[\n${lines.join(',\n')}\n]\n`).toMatchFileSnapshot(
      '../schema/preset-file-cases.json',
    );
  });
});
