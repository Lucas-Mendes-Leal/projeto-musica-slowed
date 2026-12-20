import {
  AMBIENCE_PRESET_IDS,
  AUDIO_LIMITS,
  REVERB_ROOM_TYPES,
  SPEED_PRESET_IDS,
  clampAudioSettings,
  type AudioSettings,
} from '../src/index.js';

/**
 * Fase 18 (N5.3b): o que `clampAudioSettings` responde a ajustes dentro e fora dos limites, para o app nativo
 * conferir (`AudioClampParityTest`). Os valores saem de um sorteio com semente fixa.
 */
const CASES = 160;

function random(seed: number): () => number {
  let state = seed;
  return () => {
    state = (Math.imul(state, 1103515245) + 12345) & 0x7fffffff;
    return state / 0x80000000;
  };
}

export function buildClampCases() {
  const next = random(5302);
  const pick = <T>(items: readonly T[]): T => items[Math.floor(next() * items.length)]!;
  // passa 20 % de cada ponta, com casas a mais que o arredondamento
  const around = ({ min, max }: { readonly min: number; readonly max: number }) =>
    Number((min + (next() * 1.4 - 0.2) * (max - min)).toFixed(5));
  return Array.from({ length: CASES }, () => {
    const input = {
      presetId: pick(['custom', 'custom', 'normal', 'rain', ...SPEED_PRESET_IDS]),
      enabled: next() < 0.8,
      speed: around(AUDIO_LIMITS.speed),
      preservePitch: next() < 0.5,
      pitchSemitones: around(AUDIO_LIMITS.pitchSemitones),
      reverbRoom: pick(REVERB_ROOM_TYPES),
      reverbWet: around(AUDIO_LIMITS.reverbWet),
      bassBoostDb: around(AUDIO_LIMITS.bassBoostDb),
      midGainDb: around(AUDIO_LIMITS.midGainDb),
      trebleGainDb: around(AUDIO_LIMITS.trebleGainDb),
      highPassHz: around(AUDIO_LIMITS.highPassHz),
      lowPassHz: around(AUDIO_LIMITS.lowPassHz),
      saturation: around(AUDIO_LIMITS.saturation),
      pan8dEnabled: next() < 0.5,
      pan8dRateHz: around(AUDIO_LIMITS.pan8dRateHz),
      ...(next() < 0.5 ? { ambienceId: pick(AMBIENCE_PRESET_IDS) } : {}),
      ...(next() < 0.5 ? { secondAmbienceId: pick(AMBIENCE_PRESET_IDS) } : {}),
      ...(next() < 0.4 ? { wowFlutter: around(AUDIO_LIMITS.wowFlutter) } : {}),
      ...(next() < 0.4 ? { tapeHiss: around(AUDIO_LIMITS.tapeHiss) } : {}),
      ...(next() < 0.4 ? { rainLevel: around(AUDIO_LIMITS.rainLevel) } : {}),
      ...(next() < 0.4 ? { stormLevel: around(AUDIO_LIMITS.stormLevel) } : {}),
    } as AudioSettings;
    return { input, output: clampAudioSettings(input) };
  });
}
