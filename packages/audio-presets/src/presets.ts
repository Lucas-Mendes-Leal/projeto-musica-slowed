import {
  AUDIO_LIMITS,
  OFFICIAL_PRESET_IDS,
  PRESET_IDS,
  REVERB_ROOM_TYPES,
  type AudioPresetDefinition,
  type AudioSettings,
  type OfficialPresetId,
  type PresetId,
  type ReverbRoomType,
} from './types.js';

export const DEFAULT_AUDIO_SETTINGS: Readonly<AudioSettings> = Object.freeze({
  presetId: 'normal',
  enabled: false,
  speed: AUDIO_LIMITS.speed.default,
  preservePitch: true,
  pitchSemitones: AUDIO_LIMITS.pitchSemitones.default,
  reverbRoom: 'none',
  reverbWet: AUDIO_LIMITS.reverbWet.default,
  bassBoostDb: AUDIO_LIMITS.bassBoostDb.default,
  midGainDb: AUDIO_LIMITS.midGainDb.default,
  trebleGainDb: AUDIO_LIMITS.trebleGainDb.default,
  lowPassHz: AUDIO_LIMITS.lowPassHz.default,
  pan8dEnabled: false,
  pan8dRateHz: AUDIO_LIMITS.pan8dRateHz.default,
});

export const OFFICIAL_PRESETS: readonly AudioPresetDefinition[] = [
  {
    id: 'normal',
    label: 'Normal',
    shortLabel: 'Normal',
    description: 'Som original sem efeitos (desativa todas as alterações).',
    family: 'neutral',
    settings: {
      presetId: 'normal',
      enabled: false,
      speed: 1.0,
      preservePitch: true,
      pitchSemitones: 0,
      reverbRoom: 'none',
      reverbWet: 0,
      bassBoostDb: 0,
      midGainDb: 0,
      trebleGainDb: 0,
      lowPassHz: 20000,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: null,
  },
  {
    id: 'slowed-reverb',
    label: 'Slowed + Reverb',
    shortLabel: 'Slowed + Reverb',
    description: 'Ritmo desacelerado com voz mais grave e eco amplo de salão.',
    family: 'slowed',
    settings: {
      presetId: 'slowed-reverb',
      enabled: true,
      speed: 0.85,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'hall',
      reverbWet: 0.32,
      bassBoostDb: 2.5,
      midGainDb: 0,
      trebleGainDb: -0.5,
      lowPassHz: 14000,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'slow',
      referenceSlowBpm: 80,
      referenceFastBpm: 140,
      minBpm: 68,
      idealBpm: 84,
      maxBpm: 96,
      minSpeed: 0.78,
      maxSpeed: 0.9,
    },
  },
  {
    id: 'ultra-slowed',
    label: 'Ultra Slowed',
    shortLabel: 'Ultra Slowed',
    description: 'Bem lento e profundo, com eco longo de catedral e grave encorpado.',
    family: 'slowed',
    settings: {
      presetId: 'ultra-slowed',
      enabled: true,
      speed: 0.74,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'cathedral',
      reverbWet: 0.48,
      bassBoostDb: 4.0,
      midGainDb: -1.5,
      trebleGainDb: -1.0,
      lowPassHz: 11000,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'slow',
      referenceSlowBpm: 80,
      referenceFastBpm: 140,
      minBpm: 55,
      idealBpm: 70,
      maxBpm: 80,
      minSpeed: 0.68,
      maxSpeed: 0.82,
    },
  },
  {
    id: 'nightcore',
    label: 'Nightcore',
    shortLabel: 'Nightcore',
    description: 'Acelerado com tom mais agudo, brilho leve e filtro suave anti-chiado.',
    family: 'nightcore',
    settings: {
      presetId: 'nightcore',
      enabled: true,
      speed: 1.25,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'room',
      reverbWet: 0.1,
      bassBoostDb: 1.0,
      midGainDb: 0.5,
      trebleGainDb: 1.5,
      lowPassHz: 16000,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'fast',
      referenceSlowBpm: 85,
      referenceFastBpm: 150,
      minBpm: 145,
      idealBpm: 160,
      maxBpm: 175,
      minSpeed: 1.12,
      maxSpeed: 1.32,
    },
  },
  {
    id: 'sped-up',
    label: 'Sped Up',
    shortLabel: 'Sped Up',
    description: 'Aceleração limpa e energética estilo TikTok/Shorts, com eco discreto.',
    family: 'nightcore',
    settings: {
      presetId: 'sped-up',
      enabled: true,
      speed: 1.18,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'room',
      reverbWet: 0.06,
      bassBoostDb: 0.5,
      midGainDb: 0,
      trebleGainDb: 0.5,
      lowPassHz: 17000,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'fast',
      referenceSlowBpm: 85,
      referenceFastBpm: 150,
      minBpm: 130,
      idealBpm: 145,
      maxBpm: 160,
      minSpeed: 1.08,
      maxSpeed: 1.24,
    },
  },
  {
    id: 'daycore',
    label: 'Daycore',
    shortLabel: 'Daycore',
    description: 'Desaceleração suave e acolhedora com eco de quarto quente.',
    family: 'slowed',
    settings: {
      presetId: 'daycore',
      enabled: true,
      speed: 0.88,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'room',
      reverbWet: 0.2,
      bassBoostDb: 1.5,
      midGainDb: 0,
      trebleGainDb: -0.5,
      lowPassHz: 13000,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'slow',
      referenceSlowBpm: 80,
      referenceFastBpm: 140,
      minBpm: 75,
      idealBpm: 92,
      maxBpm: 105,
      minSpeed: 0.82,
      maxSpeed: 0.93,
    },
  },
  {
    id: 'lofi',
    label: 'Lo-Fi / Quarto ao Lado',
    shortLabel: 'Lo-Fi',
    description: 'Agudos abafados e graves macios, como ouvir a música de outro cômodo.',
    family: 'atmospheric',
    settings: {
      presetId: 'lofi',
      enabled: true,
      speed: 0.94,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'room',
      reverbWet: 0.26,
      bassBoostDb: 2.0,
      midGainDb: -1.0,
      trebleGainDb: -3.0,
      lowPassHz: 4200,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'slow',
      referenceSlowBpm: 80,
      referenceFastBpm: 140,
      minBpm: 72,
      idealBpm: 86,
      maxBpm: 98,
      minSpeed: 0.86,
      maxSpeed: 0.96,
    },
  },
  {
    id: '8d-audio',
    label: '8D Audio',
    shortLabel: '8D Audio',
    description: 'Movimento espacial suave entre esquerda e direita com eco etéreo (ideal de fone).',
    family: 'atmospheric',
    settings: {
      presetId: '8d-audio',
      enabled: true,
      speed: 1.0,
      preservePitch: true,
      pitchSemitones: 0,
      reverbRoom: 'dream',
      reverbWet: 0.35,
      bassBoostDb: 1.0,
      midGainDb: 0,
      trebleGainDb: 0,
      lowPassHz: 18000,
      pan8dEnabled: true,
      pan8dRateHz: 0.14,
    },
    autoBpm: null,
  },
];

const CUSTOM_PRESET_TEMPLATE: AudioPresetDefinition = {
  id: 'custom',
  label: 'Personalizado',
  shortLabel: 'Personalizado',
  description: 'Ajuste manual criado pelo usuário.',
  family: 'neutral',
  settings: {
    ...DEFAULT_AUDIO_SETTINGS,
    presetId: 'custom',
    enabled: true,
  },
  autoBpm: null,
};

const PRESET_MAP: ReadonlyMap<OfficialPresetId, AudioPresetDefinition> = new Map(
  OFFICIAL_PRESETS.map((preset) => [preset.id as OfficialPresetId, preset]),
);

export function isOfficialPresetId(value: string): value is OfficialPresetId {
  return (OFFICIAL_PRESET_IDS as readonly string[]).includes(value);
}

export function isPresetId(value: string): value is PresetId {
  return (PRESET_IDS as readonly string[]).includes(value);
}

export function isReverbRoomType(value: string): value is ReverbRoomType {
  return (REVERB_ROOM_TYPES as readonly string[]).includes(value);
}

function clonePresetDefinition(preset: AudioPresetDefinition): AudioPresetDefinition {
  return {
    ...preset,
    settings: { ...preset.settings },
    autoBpm: preset.autoBpm ? { ...preset.autoBpm } : null,
  };
}

export function getPresetById(id: PresetId): AudioPresetDefinition {
  if (id === 'custom') {
    return clonePresetDefinition(CUSTOM_PRESET_TEMPLATE);
  }
  const found = PRESET_MAP.get(id);
  if (!found) {
    return clonePresetDefinition(OFFICIAL_PRESETS[0]!);
  }
  return clonePresetDefinition(found);
}
