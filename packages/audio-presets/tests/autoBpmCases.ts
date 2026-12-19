import {
  OFFICIAL_PRESETS,
  computeAutoSettings,
  mixAmbienceIntoSettings,
  type AmbiencePresetId,
  type AudioSettings,
  type PresetId,
  type SpectralProfile,
} from '../src/index.js';

/**
 * Fase 18 (N4.10b): o que `computeAutoSettings` responde numa grade de ritmos e timbres, para o app nativo
 * conferir (`AutoBpmParityTest`). De cada resposta vão só os campos que o Automático pode mudar.
 */
const BPMS: readonly (number | null)[] = [null, 30, 40, 58, 72, 80, 85, 96, 103, 110, 119, 128, 145, 160, 172, 200, 240, 300];

const profile = (
  subBassPct: number,
  muddinessPct: number,
  sibilancePct: number,
  brightnessHz: number,
): SpectralProfile => ({ subBassPct, muddinessPct, sibilancePct, brightnessHz });

/** Em volta de cada limite da conta: subgrave 45/58/75, embolado 13/22/36, sibilância 0,65, brilho 2.400 Hz. */
const PROFILES: readonly SpectralProfile[] = [
  profile(20, 8, 0.2, 1500),
  profile(45, 13, 0.6, 2400),
  profile(52.37, 10, 0.3, 1800),
  profile(58, 14.5, 0.4, 1200),
  profile(90, 5, 0.1, 400),
  profile(30, 22.01, 0.5, 2000),
  profile(25, 29.4, 0.65, 2100),
  profile(10, 60, 3.5, 2401),
  profile(48.9, 25.3, 1.81, 3233),
  profile(5, 6, 0.9, 5200),
];

const MIXES: readonly (readonly [AmbiencePresetId, AmbiencePresetId | null])[] = [
  ['rain', null],
  ['bass-boost', null],
  ['cassette', 'rain'],
];

function changing(s: AudioSettings) {
  const { speed, reverbRoom, reverbWet, bassBoostDb, midGainDb, trebleGainDb, highPassHz, lowPassHz } = s;
  return { speed, reverbRoom, reverbWet, bassBoostDb, midGainDb, trebleGainDb, highPassHz, lowPassHz };
}

function buildCase(presetId: PresetId, bpm: number | null, timbre: SpectralProfile | null) {
  const rec = computeAutoSettings(presetId, bpm, timbre);
  return {
    presetId,
    bpm,
    timbre,
    detectedBpm: rec.detectedBpm,
    targetBpm: rec.targetBpm,
    recommendedSpeed: rec.recommendedSpeed,
    clamped: rec.clamped,
    explanation: rec.explanation,
    settings: changing(rec.settings),
  };
}

export function buildAutoBpmCases() {
  const cases = [];
  for (const preset of OFFICIAL_PRESETS) {
    const auto = Boolean(preset.autoBpm);
    for (const bpm of auto ? BPMS : [null, 120]) cases.push(buildCase(preset.id, bpm, null));
    for (const timbre of PROFILES) {
      for (const bpm of auto ? [null, 70, 101, 150] : [120]) cases.push(buildCase(preset.id, bpm, timbre));
    }
    if (!auto) continue;
    for (const [a, b] of MIXES) {
      const base = buildCase(preset.id, 96, PROFILES[8]!);
      const { settings } = computeAutoSettings(preset.id, 96, PROFILES[8]!);
      cases.push({ ...base, mix: [a, b], settings: changing(mixAmbienceIntoSettings(settings, a, b)) });
    }
  }
  return cases;
}
