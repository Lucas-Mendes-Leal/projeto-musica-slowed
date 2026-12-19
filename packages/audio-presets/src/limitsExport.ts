import { ROOM_LABELS_PT, describeStaticPreset } from './autoBpm.js';
import {
  BLOCKED_AMBIENCE_PAIRS,
  COMBINATION_LIMITS,
  DEFAULT_AUDIO_SETTINGS,
  OFFICIAL_PRESETS,
} from './presets.js';
import {
  AMBIENCE_GROUP_LABELS,
  AMBIENCE_GROUP_ORDER,
  AMBIENCE_GROUPS,
  AMBIENCE_PRESET_IDS,
  AUDIO_LIMITS,
  PRESET_FAMILIES,
  REVERB_ROOM_TYPES,
  SCHEMA_VERSION,
  SPEED_PRESET_IDS,
} from './types.js';

/**
 * Fase 18 (N2.2): limites, listas e regras de mistura numa forma simples, para o app nativo
 * gerar o catálogo Kotlin (`apps/android/core/presets`). Gera `schema/audio-limits.json`;
 * um teste garante que o arquivo continua igual a este código.
 */
export function buildAudioLimitsExport() {
  return {
    schemaVersion: SCHEMA_VERSION,
    limits: AUDIO_LIMITS,
    combinationLimits: COMBINATION_LIMITS,
    defaultSettings: DEFAULT_AUDIO_SETTINGS,
    speedPresetIds: SPEED_PRESET_IDS,
    ambiencePresetIds: AMBIENCE_PRESET_IDS,
    ambienceGroups: AMBIENCE_GROUPS,
    ambienceGroupOrder: AMBIENCE_GROUP_ORDER,
    ambienceGroupLabels: AMBIENCE_GROUP_LABELS,
    blockedAmbiencePairs: BLOCKED_AMBIENCE_PAIRS.map(([a, b, reason]) => ({ a, b, reason })),
    reverbRoomTypes: REVERB_ROOM_TYPES,
    presetFamilies: PRESET_FAMILIES,
    // N4.10b: textos do modo Automático
    reverbRoomLabels: ROOM_LABELS_PT,
    staticPresetExplanations: Object.fromEntries(
      OFFICIAL_PRESETS.filter((p) => !p.autoBpm).map((p) => [p.id, describeStaticPreset(p.id)]),
    ),
  };
}
