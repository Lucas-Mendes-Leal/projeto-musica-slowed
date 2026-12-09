export const SCHEMA_VERSION = 1 as const;
export const APP_IDENTIFIER = 'slowcore-studio' as const;

export const OFFICIAL_PRESET_IDS = [
  'normal',
  'slowed-reverb',
  'super-slowed',
  'ultra-slowed',
  'daycore',
  'nightcore',
  'sped-up',
  'lofi',
  'muffled',
  'underwater',
  'vintage-radio',
  'bass-boost',
  '8d-audio',
  'empty-mall',
  'concert-hall',
  'phonk-drive',
  'cassette',
  'rain',
  'storm',
] as const;

export const PRESET_IDS = [...OFFICIAL_PRESET_IDS, 'custom'] as const;

/** Presets que definem a velocidade/tom (Fase 6: base da mistura). */
export const SPEED_PRESET_IDS = [
  'slowed-reverb',
  'super-slowed',
  'ultra-slowed',
  'daycore',
  'nightcore',
  'sped-up',
] as const satisfies readonly OfficialPresetIdLiteral[];

/** Presets de ambiente que podem ser misturados com um preset de velocidade (Fase 6). */
export const AMBIENCE_PRESET_IDS = [
  'lofi',
  'muffled',
  'underwater',
  'vintage-radio',
  'bass-boost',
  '8d-audio',
  'empty-mall',
  'concert-hall',
  'phonk-drive',
  'cassette',
  'rain',
  'storm',
] as const satisfies readonly OfficialPresetIdLiteral[];

type OfficialPresetIdLiteral = (typeof OFFICIAL_PRESET_IDS)[number];

/**
 * Fase 7: grupos de ambiente. Na mistura vale **um ambiente por grupo**, no máximo 2 ambientes.
 * A ordem dos grupos aqui é a ordem fixa da mistura (o primeiro define médios e agudos).
 */
export const AMBIENCE_GROUPS = {
  timbre: ['lofi', 'muffled', 'underwater', 'vintage-radio'],
  place: ['empty-mall', 'concert-hall', '8d-audio'],
  bass: ['bass-boost', 'phonk-drive'],
  tape: ['cassette'],
  rain: ['rain', 'storm'],
} as const satisfies Record<string, readonly (typeof AMBIENCE_PRESET_IDS)[number][]>;

export type AmbienceGroup = keyof typeof AMBIENCE_GROUPS;

export const AMBIENCE_GROUP_ORDER = ['timbre', 'place', 'bass', 'tape', 'rain'] as const satisfies readonly AmbienceGroup[];

export const AMBIENCE_GROUP_LABELS: Record<AmbienceGroup, string> = {
  timbre: 'Timbre',
  place: 'Lugar',
  bass: 'Grave',
  tape: 'Fita',
  rain: 'Chuva',
};

export const REVERB_ROOM_TYPES = [
  'none',
  'room',
  'hall',
  'cathedral',
  'dream',
] as const;

export const PRESET_FAMILIES = [
  'neutral',
  'slowed',
  'nightcore',
  'atmospheric',
] as const;

export const CUSTOM_PRESET_FAMILIES = [
  'slowed',
  'nightcore',
  'atmospheric',
] as const;

export type OfficialPresetId = (typeof OFFICIAL_PRESET_IDS)[number];
export type PresetId = (typeof PRESET_IDS)[number];
export type ReverbRoomType = (typeof REVERB_ROOM_TYPES)[number];
export type PresetFamily = (typeof PRESET_FAMILIES)[number];
export type CustomPresetFamily = (typeof CUSTOM_PRESET_FAMILIES)[number];
export type SpeedPresetId = (typeof SPEED_PRESET_IDS)[number];
export type AmbiencePresetId = (typeof AMBIENCE_PRESET_IDS)[number];

export interface NumericLimit {
  readonly min: number;
  readonly max: number;
  readonly default: number;
}

export const AUDIO_LIMITS = {
  speed: { min: 0.5, max: 1.5, default: 1.0 },
  pitchSemitones: { min: -7, max: 7, default: 0 },
  reverbWet: { min: 0, max: 0.8, default: 0 },
  bassBoostDb: { min: -6, max: 10, default: 0 },
  midGainDb: { min: -6, max: 6, default: 0 },
  trebleGainDb: { min: -6, max: 6, default: 0 },
  highPassHz: { min: 20, max: 1200, default: 20 },
  lowPassHz: { min: 400, max: 20000, default: 20000 },
  saturation: { min: 0, max: 1, default: 0 },
  pan8dRateHz: { min: 0.05, max: 0.4, default: 0.14 },
  wowFlutter: { min: 0, max: 1, default: 0 },
  tapeHiss: { min: 0, max: 1, default: 0 },
  rainLevel: { min: 0, max: 1, default: 0 },
  stormLevel: { min: 0, max: 1, default: 0 },
  bpm: { min: 40, max: 240 },
} as const satisfies Record<string, NumericLimit | { readonly min: number; readonly max: number }>;

export interface AudioSettings {
  presetId: PresetId;
  enabled: boolean;
  speed: number;
  preservePitch: boolean;
  pitchSemitones: number;
  reverbRoom: ReverbRoomType;
  reverbWet: number;
  bassBoostDb: number;
  midGainDb: number;
  trebleGainDb: number;
  highPassHz: number;
  lowPassHz: number;
  saturation: number;
  pan8dEnabled: boolean;
  pan8dRateHz: number;
  /**
   * Fase 6: ambiente misturado ao preset de velocidade em `presetId`
   * (ex.: `nightcore` + `underwater`). Ausente ou `null` = sem mistura.
   */
  ambienceId?: AmbiencePresetId | null;
  /**
   * Fase 7: segundo ambiente da mistura (outro grupo, par liberado). Sempre guardado na ordem
   * fixa dos grupos, então "Bass + Chuva" e "Chuva + Bass" geram o mesmo dado. Só vale junto de
   * `ambienceId`; ausente = um ambiente só.
   */
  secondAmbienceId?: AmbiencePresetId | null;
  /**
   * Etapa 6.4 (opcionais, ausente = 0): oscilação de fita (*wow/flutter*, 0–1), chiado de fita
   * (0–1), chuva calma e tempestade (0–1; gravações CC0 que acompanham o volume da música,
   * 0,5 ≈ 14 LU abaixo dela). Só existem nos presets Fita Cassete, Chuva e Tempestade e nas
   * misturas com eles; dados antigos continuam válidos.
   */
  wowFlutter?: number;
  tapeHiss?: number;
  rainLevel?: number;
  stormLevel?: number;
}

/** Campos de textura da Etapa 6.4 (opcionais, omitidos quando valem 0). */
export const TEXTURE_FIELDS = ['wowFlutter', 'tapeHiss', 'rainLevel', 'stormLevel'] as const;
export type TextureField = (typeof TEXTURE_FIELDS)[number];

export interface AutoBpmTargetRange {
  direction: 'slow' | 'fast';
  referenceSlowBpm: number;
  referenceFastBpm: number;
  minBpm: number;
  idealBpm: number;
  maxBpm: number;
  minSpeed: number;
  maxSpeed: number;
}

export interface AudioPresetDefinition {
  id: PresetId;
  label: string;
  shortLabel: string;
  description: string;
  family: PresetFamily;
  settings: AudioSettings;
  autoBpm: AutoBpmTargetRange | null;
}

export interface CustomPreset {
  id: string;
  name: string;
  family?: CustomPresetFamily;
  createdAt: string;
  settings: AudioSettings;
}

export interface PresetExportEnvelope {
  schemaVersion: typeof SCHEMA_VERSION;
  app: typeof APP_IDENTIFIER;
  exportedAt: string;
  presets: CustomPreset[];
}

export interface SpectralProfile {
  readonly subBassPct: number;
  readonly muddinessPct: number;
  readonly sibilancePct: number;
  readonly brightnessHz: number;
}

export interface AutoBpmRecommendation {
  detectedBpm: number | null;
  targetBpm: number;
  recommendedSpeed: number;
  clamped: boolean;
  explanation: string;
  settings: AudioSettings;
}
