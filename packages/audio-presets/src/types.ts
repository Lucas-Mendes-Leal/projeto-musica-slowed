export const SCHEMA_VERSION = 1 as const;
export const APP_IDENTIFIER = 'slowcore-studio' as const;

export const OFFICIAL_PRESET_IDS = [
  'normal',
  'slowed-reverb',
  'ultra-slowed',
  'nightcore',
  'sped-up',
  'daycore',
  'lofi',
  '8d-audio',
] as const;

export const PRESET_IDS = [...OFFICIAL_PRESET_IDS, 'custom'] as const;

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

export type OfficialPresetId = (typeof OFFICIAL_PRESET_IDS)[number];
export type PresetId = (typeof PRESET_IDS)[number];
export type ReverbRoomType = (typeof REVERB_ROOM_TYPES)[number];
export type PresetFamily = (typeof PRESET_FAMILIES)[number];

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
  lowPassHz: { min: 2500, max: 20000, default: 20000 },
  pan8dRateHz: { min: 0.05, max: 0.4, default: 0.14 },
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
  lowPassHz: number;
  pan8dEnabled: boolean;
  pan8dRateHz: number;
}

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
  createdAt: string;
  settings: AudioSettings;
}

export interface PresetExportEnvelope {
  schemaVersion: typeof SCHEMA_VERSION;
  app: typeof APP_IDENTIFIER;
  exportedAt: string;
  presets: CustomPreset[];
}

export interface AutoBpmRecommendation {
  detectedBpm: number | null;
  targetBpm: number;
  recommendedSpeed: number;
  clamped: boolean;
  explanation: string;
  settings: AudioSettings;
}
