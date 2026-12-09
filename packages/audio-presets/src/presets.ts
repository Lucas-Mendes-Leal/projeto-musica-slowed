import {
  AMBIENCE_PRESET_IDS,
  AUDIO_LIMITS,
  TEXTURE_FIELDS,
  OFFICIAL_PRESET_IDS,
  SPEED_PRESET_IDS,
  PRESET_IDS,
  REVERB_ROOM_TYPES,
  type AmbiencePresetId,
  type AudioPresetDefinition,
  type AudioSettings,
  type OfficialPresetId,
  type PresetId,
  type ReverbRoomType,
  type SpeedPresetId,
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
  highPassHz: AUDIO_LIMITS.highPassHz.default,
  lowPassHz: AUDIO_LIMITS.lowPassHz.default,
  saturation: AUDIO_LIMITS.saturation.default,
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
      highPassHz: 20,
      lowPassHz: 20000,
      saturation: 0,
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
      reverbWet: 0.36,
      bassBoostDb: 2.5,
      midGainDb: 0,
      trebleGainDb: -0.5,
      highPassHz: 20,
      lowPassHz: 14000,
      saturation: 0,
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
    id: 'super-slowed',
    label: 'Super Slowed',
    shortLabel: 'Super Slowed',
    description: 'Mais lento e hipnótico que o Slowed padrão, com eco longo de salão.',
    family: 'slowed',
    settings: {
      presetId: 'super-slowed',
      enabled: true,
      speed: 0.76,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'hall',
      reverbWet: 0.42,
      bassBoostDb: 3.5,
      midGainDb: -1.0,
      trebleGainDb: -1.0,
      highPassHz: 20,
      lowPassHz: 12000,
      saturation: 0,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'slow',
      referenceSlowBpm: 80,
      referenceFastBpm: 140,
      minBpm: 60,
      idealBpm: 76,
      maxBpm: 88,
      minSpeed: 0.72,
      maxSpeed: 0.82,
    },
  },
  {
    id: 'ultra-slowed',
    label: 'Ultra Slowed',
    shortLabel: 'Ultra Slowed',
    description: 'Extremamente lento e profundo, com eco longo de catedral e grave encorpado.',
    family: 'slowed',
    settings: {
      presetId: 'ultra-slowed',
      enabled: true,
      speed: 0.68,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'cathedral',
      reverbWet: 0.52,
      bassBoostDb: 4.5,
      midGainDb: -1.5,
      trebleGainDb: -1.5,
      highPassHz: 20,
      lowPassHz: 10000,
      saturation: 0,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'slow',
      referenceSlowBpm: 80,
      referenceFastBpm: 140,
      minBpm: 50,
      idealBpm: 64,
      maxBpm: 76,
      minSpeed: 0.64,
      maxSpeed: 0.74,
    },
  },
  {
    id: 'daycore',
    label: 'Daycore',
    shortLabel: 'Daycore',
    description: 'Anti-Nightcore: mais lento e voz bem grave, limpo e sem eco.',
    family: 'slowed',
    settings: {
      presetId: 'daycore',
      enabled: true,
      speed: 0.81,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'none',
      reverbWet: 0,
      bassBoostDb: 1.5,
      midGainDb: 0,
      trebleGainDb: -0.5,
      highPassHz: 20,
      lowPassHz: 15000,
      saturation: 0,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'slow',
      referenceSlowBpm: 80,
      referenceFastBpm: 140,
      minBpm: 66,
      idealBpm: 82,
      maxBpm: 96,
      minSpeed: 0.76,
      maxSpeed: 0.86,
    },
  },
  {
    id: 'nightcore',
    label: 'Nightcore',
    shortLabel: 'Nightcore',
    description: 'Bem acelerado com voz mais aguda, brilho leve e filtro anti-chiado.',
    family: 'nightcore',
    settings: {
      presetId: 'nightcore',
      enabled: true,
      speed: 1.28,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'room',
      reverbWet: 0.05,
      bassBoostDb: 1.0,
      midGainDb: 0.5,
      trebleGainDb: 1.5,
      highPassHz: 20,
      lowPassHz: 16000,
      saturation: 0,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'fast',
      referenceSlowBpm: 85,
      referenceFastBpm: 150,
      minBpm: 145,
      idealBpm: 162,
      maxBpm: 178,
      minSpeed: 1.15,
      maxSpeed: 1.34,
    },
  },
  {
    id: 'sped-up',
    label: 'Sped Up',
    shortLabel: 'Sped Up',
    description: 'Aceleração limpa estilo TikTok/Shorts, sem eco e mais suave que Nightcore.',
    family: 'nightcore',
    settings: {
      presetId: 'sped-up',
      enabled: true,
      speed: 1.15,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'none',
      reverbWet: 0,
      bassBoostDb: 0.5,
      midGainDb: 0,
      trebleGainDb: 0.5,
      highPassHz: 20,
      lowPassHz: 17500,
      saturation: 0,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'fast',
      referenceSlowBpm: 85,
      referenceFastBpm: 150,
      minBpm: 128,
      idealBpm: 142,
      maxBpm: 158,
      minSpeed: 1.08,
      maxSpeed: 1.22,
    },
  },
  {
    id: 'lofi',
    label: 'Lo-Fi Vinil',
    shortLabel: 'Lo-Fi Vinil',
    description: 'Som quente de vinil/fita com leve saturação analógica e agudos macios.',
    family: 'atmospheric',
    settings: {
      presetId: 'lofi',
      enabled: true,
      speed: 0.95,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'room',
      reverbWet: 0.18,
      bassBoostDb: 1.5,
      midGainDb: 0.5,
      trebleGainDb: -2.5,
      highPassHz: 120,
      lowPassHz: 4500,
      saturation: 0.22,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: {
      direction: 'slow',
      referenceSlowBpm: 80,
      referenceFastBpm: 140,
      minBpm: 74,
      idealBpm: 88,
      maxBpm: 100,
      minSpeed: 0.9,
      maxSpeed: 0.98,
    },
  },
  {
    id: 'muffled',
    label: 'Quarto ao Lado',
    shortLabel: 'Quarto ao Lado',
    description: 'Abafado atrás da parede (efeito festa no banheiro / outro cômodo).',
    family: 'atmospheric',
    settings: {
      presetId: 'muffled',
      enabled: true,
      speed: 0.98,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'room',
      reverbWet: 0.24,
      bassBoostDb: 2.0,
      midGainDb: -2.5,
      trebleGainDb: -5.0,
      highPassHz: 40,
      lowPassHz: 950,
      saturation: 0.05,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: null,
  },
  {
    id: 'underwater',
    label: "Debaixo d'Água",
    shortLabel: "Debaixo d'Água",
    description: 'Som submerso com corte profundo de agudos e eco longo etéreo.',
    family: 'atmospheric',
    settings: {
      presetId: 'underwater',
      enabled: true,
      speed: 0.92,
      preservePitch: false,
      pitchSemitones: 0,
      reverbRoom: 'dream',
      reverbWet: 0.45,
      bassBoostDb: 2.5,
      midGainDb: -3.0,
      trebleGainDb: -6.0,
      highPassHz: 30,
      lowPassHz: 520,
      saturation: 0,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: null,
  },
  {
    id: 'vintage-radio',
    label: 'Rádio Antigo',
    shortLabel: 'Rádio Antigo',
    description: 'Timbre retrô de rádio AM / telefone, cortando graves e agudos com leve crunch.',
    family: 'atmospheric',
    settings: {
      presetId: 'vintage-radio',
      enabled: true,
      speed: 1.0,
      preservePitch: true,
      pitchSemitones: 0,
      reverbRoom: 'none',
      reverbWet: 0,
      bassBoostDb: -5.5,
      midGainDb: 4.0,
      trebleGainDb: -4.5,
      highPassHz: 380,
      lowPassHz: 3000,
      saturation: 0.45,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: null,
  },
  {
    id: 'bass-boost',
    label: 'Bass Boosted',
    shortLabel: 'Bass Boosted',
    description: 'Velocidade e voz originais com reforço limpo de graves protegido por limiter.',
    family: 'atmospheric',
    settings: {
      presetId: 'bass-boost',
      enabled: true,
      speed: 1.0,
      preservePitch: true,
      pitchSemitones: 0,
      reverbRoom: 'none',
      reverbWet: 0,
      bassBoostDb: 7.0,
      midGainDb: -0.5,
      trebleGainDb: 0.5,
      highPassHz: 20,
      lowPassHz: 20000,
      saturation: 0.1,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: null,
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
      highPassHz: 20,
      lowPassHz: 18000,
      saturation: 0,
      pan8dEnabled: true,
      pan8dRateHz: 0.14,
    },
    autoBpm: null,
  },  {
    id: 'empty-mall',
    label: 'Shopping Vazio',
    shortLabel: 'Shopping Vazio',
    description: 'Música no som ambiente de um shopping vazio: eco gigante de catedral e agudos suaves (estética vaporwave).',
    family: 'atmospheric',
    settings: {
      presetId: 'empty-mall',
      enabled: true,
      speed: 1.0,
      preservePitch: true,
      pitchSemitones: 0,
      reverbRoom: 'cathedral',
      reverbWet: 0.55,
      bassBoostDb: 2.5,
      midGainDb: -1.0,
      trebleGainDb: -2.5,
      highPassHz: 60,
      lowPassHz: 7000,
      saturation: 0.04,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: null,
  },
  {
    id: 'concert-hall',
    label: 'Show ao Vivo',
    shortLabel: 'Show ao Vivo',
    description: 'Eco de salão grande, como se a música tocasse ao vivo numa arena.',
    family: 'atmospheric',
    settings: {
      presetId: 'concert-hall',
      enabled: true,
      speed: 1.0,
      preservePitch: true,
      pitchSemitones: 0,
      reverbRoom: 'hall',
      reverbWet: 0.42,
      bassBoostDb: 1.5,
      midGainDb: 0,
      trebleGainDb: -1.0,
      highPassHz: 40,
      lowPassHz: 15000,
      saturation: 0,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: null,
  },
  {
    id: 'phonk-drive',
    label: 'Phonk',
    shortLabel: 'Phonk',
    description: 'Grave pesado e saturado no estilo drift phonk, com limiter anti-estouro.',
    family: 'atmospheric',
    settings: {
      presetId: 'phonk-drive',
      enabled: true,
      speed: 1.0,
      preservePitch: true,
      pitchSemitones: 0,
      reverbRoom: 'room',
      reverbWet: 0.08,
      bassBoostDb: 6.5,
      midGainDb: -1.5,
      trebleGainDb: 0,
      highPassHz: 25,
      lowPassHz: 12000,
      saturation: 0.42,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
    },
    autoBpm: null,
  },
  {
    id: 'cassette',
    label: 'Fita Cassete',
    shortLabel: 'Fita Cassete',
    description: 'Fita K7 antiga: som que oscila de leve, chiado de fita e agudos gastos.',
    family: 'atmospheric',
    settings: {
      presetId: 'cassette',
      enabled: true,
      speed: 1.0,
      preservePitch: true,
      pitchSemitones: 0,
      reverbRoom: 'room',
      reverbWet: 0.06,
      bassBoostDb: 1.5,
      midGainDb: 0.5,
      trebleGainDb: -3,
      highPassHz: 45,
      lowPassHz: 9500,
      saturation: 0.18,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
      wowFlutter: 0.5,
      tapeHiss: 0.45,
    },
    autoBpm: null,
  },
  {
    id: 'rain',
    label: 'Chuva',
    shortLabel: 'Chuva',
    description: 'Chuva calma de verdade ao fundo (gravação CC0), acompanhando o volume da música.',
    family: 'atmospheric',
    settings: {
      presetId: 'rain',
      enabled: true,
      speed: 1.0,
      preservePitch: true,
      pitchSemitones: 0,
      reverbRoom: 'room',
      reverbWet: 0.18,
      bassBoostDb: 0.5,
      midGainDb: 0,
      trebleGainDb: -2,
      highPassHz: 30,
      lowPassHz: 10000,
      saturation: 0,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
      rainLevel: 0.5,
    },
    autoBpm: null,
  },
  {
    id: 'storm',
    label: 'Tempestade',
    shortLabel: 'Tempestade',
    description: 'Chuva forte com trovões ao fundo (gravação CC0), acompanhando o volume da música.',
    family: 'atmospheric',
    settings: {
      presetId: 'storm',
      enabled: true,
      speed: 1.0,
      preservePitch: true,
      pitchSemitones: 0,
      reverbRoom: 'room',
      reverbWet: 0.12,
      bassBoostDb: 1,
      midGainDb: 0,
      trebleGainDb: -1.5,
      highPassHz: 25,
      lowPassHz: 12000,
      saturation: 0,
      pan8dEnabled: false,
      pan8dRateHz: 0.14,
      stormLevel: 0.5,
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

// ---------------------------------------------------------------------------
// Fase 6 — mistura de um preset de velocidade com um preset de ambiente
// ---------------------------------------------------------------------------

/** Limites extras da mistura (além de AUDIO_LIMITS), para não embolar nem estourar. */
export const COMBINATION_LIMITS = {
  maxReverbWet: 0.6,
  maxBassBoostDb: 7,
} as const;

export function isSpeedPresetId(value: unknown): value is SpeedPresetId {
  return typeof value === 'string' && (SPEED_PRESET_IDS as readonly string[]).includes(value);
}

export function isAmbiencePresetId(value: unknown): value is AmbiencePresetId {
  return typeof value === 'string' && (AMBIENCE_PRESET_IDS as readonly string[]).includes(value);
}

function roundTo(value: number, decimals: number): number {
  const factor = 10 ** decimals;
  return Math.round(value * factor) / factor;
}

/**
 * Junta um preset de velocidade (Slowed, Nightcore...) com um de ambiente (Debaixo d'Água,
 * Phonk...). Sem ambiente, devolve o preset de velocidade igual ao de hoje; com `normal`,
 * devolve o ambiente sozinho, também igual ao de hoje.
 *
 * Regras: velocidade/tom do preset de velocidade; corte de agudos = o menor (mantém o
 * anti-chiado do Nightcore); corte de graves e saturação = o maior; um só eco, o mais forte
 * (sala + mistura juntos, com teto); graves = o corte do ambiente, se ele cortar, senão o maior
 * (com teto); médios, agudos e 8D do ambiente.
 */
export function combinePresets(
  speedId: SpeedPresetId | 'normal',
  ambienceId: AmbiencePresetId | null,
): AudioSettings {
  if (ambienceId === null) {
    return getPresetById(speedId).settings;
  }
  if (speedId === 'normal') {
    return getPresetById(ambienceId).settings;
  }
  return mixAmbienceIntoSettings(getPresetById(speedId).settings, ambienceId);
}

/**
 * Mesma mistura de `combinePresets`, mas partindo de configurações já prontas de um preset de
 * velocidade (ex.: o modo Automático, que ajusta a velocidade pelo BPM). Se a base não for de
 * um preset de velocidade, ela volta sem mudança.
 */
export function mixAmbienceIntoSettings(
  base: AudioSettings,
  ambienceId: AmbiencePresetId,
): AudioSettings {
  if (!isSpeedPresetId(base.presetId)) {
    return base;
  }
  const speed = base;
  const ambience = getPresetById(ambienceId).settings;

  const speedWet = speed.reverbRoom === 'none' ? 0 : speed.reverbWet;
  const ambienceWet = ambience.reverbRoom === 'none' ? 0 : ambience.reverbWet;
  const reverbSource = ambienceWet >= speedWet ? ambience : speed;
  const reverbRoom: ReverbRoomType = reverbSource.reverbRoom;
  const reverbWet =
    reverbRoom === 'none'
      ? 0
      : Math.min(COMBINATION_LIMITS.maxReverbWet, Math.max(speedWet, ambienceWet));

  const bassBoostDb =
    ambience.bassBoostDb < 0
      ? ambience.bassBoostDb
      : Math.min(COMBINATION_LIMITS.maxBassBoostDb, Math.max(speed.bassBoostDb, ambience.bassBoostDb));

  return {
    presetId: speed.presetId,
    enabled: true,
    speed: speed.speed,
    preservePitch: speed.preservePitch,
    pitchSemitones: speed.pitchSemitones,
    reverbRoom,
    reverbWet: roundTo(reverbWet, 2),
    bassBoostDb: roundTo(bassBoostDb, 1),
    midGainDb: ambience.midGainDb,
    trebleGainDb: ambience.trebleGainDb,
    highPassHz: Math.max(speed.highPassHz, ambience.highPassHz),
    lowPassHz: Math.min(speed.lowPassHz, ambience.lowPassHz),
    saturation: Math.max(speed.saturation, ambience.saturation),
    pan8dEnabled: ambience.pan8dEnabled,
    pan8dRateHz: ambience.pan8dRateHz,
    ambienceId,
    // Etapa 6.4: fita e chuva vêm do ambiente (presets de velocidade não têm textura)
    ...pickTextureFields(ambience),
  };
}

/** Nome para mostrar, ex.: "Nightcore + Debaixo d'Água". */
export function combinedPresetLabel(
  speedId: SpeedPresetId | 'normal',
  ambienceId: AmbiencePresetId | null,
): string {
  if (ambienceId === null) {
    return getPresetById(speedId).shortLabel;
  }
  if (speedId === 'normal') {
    return getPresetById(ambienceId).shortLabel;
  }
  return `${getPresetById(speedId).shortLabel} + ${getPresetById(ambienceId).shortLabel}`;
}

function pickTextureFields(settings: AudioSettings): Partial<AudioSettings> {
  const out: Partial<AudioSettings> = {};
  for (const field of TEXTURE_FIELDS) {
    const value = settings[field] ?? 0;
    if (value > 0) {
      out[field] = value;
    }
  }
  return out;
}

/** Uma mistura pronta (velocidade + ambiente), para conferir a paridade com o Python. */
export interface PresetCombinationEntry {
  readonly speedId: SpeedPresetId | 'normal';
  readonly ambienceId: AmbiencePresetId | null;
  readonly label: string;
  readonly settings: AudioSettings;
}

/**
 * Todas as misturas possíveis (Normal e cada preset de velocidade × nenhum ou cada ambiente).
 * Gera `schema/preset-combinations.json`, que o backend Python usa no teste de paridade.
 */
export function buildPresetCombinations(): PresetCombinationEntry[] {
  const entries: PresetCombinationEntry[] = [];
  for (const speedId of ['normal', ...SPEED_PRESET_IDS] as const) {
    for (const ambienceId of [null, ...AMBIENCE_PRESET_IDS] as const) {
      entries.push({
        speedId,
        ambienceId,
        label: combinedPresetLabel(speedId, ambienceId),
        settings: combinePresets(speedId, ambienceId),
      });
    }
  }
  return entries;
}
