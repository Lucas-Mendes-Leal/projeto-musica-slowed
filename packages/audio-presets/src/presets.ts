import {
  AMBIENCE_GROUPS,
  AMBIENCE_GROUP_LABELS,
  AMBIENCE_GROUP_ORDER,
  AMBIENCE_PRESET_IDS,
  AUDIO_LIMITS,
  TEXTURE_FIELDS,
  OFFICIAL_PRESET_IDS,
  SPEED_PRESET_IDS,
  PRESET_IDS,
  REVERB_ROOM_TYPES,
  type AmbienceGroup,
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
// Fases 6 e 7 — mistura de um preset de velocidade com 1 ou 2 presets de ambiente
// ---------------------------------------------------------------------------

/** Limites extras da mistura (além de AUDIO_LIMITS), para não embolar nem estourar. */
export const COMBINATION_LIMITS = {
  maxReverbWet: 0.6,
  maxBassBoostDb: 7,
  /** Fase 7: teto da saturação somada (o maior preset sozinho, Rádio Antigo, já usa 0,45). */
  maxSaturation: 0.45,
} as const;

/**
 * Fase 7: pares de grupos diferentes que mesmo assim não combinam, com o motivo em português.
 * Rádio Antigo corta grave (380 Hz, −5,5 dB) e os de Grave somam: sobra só distorção.
 * Debaixo d'Água abafa tudo, mas a chuva entra depois dos filtros e ficaria nítida por cima.
 */
export const BLOCKED_AMBIENCE_PAIRS: readonly (readonly [AmbiencePresetId, AmbiencePresetId, string])[] = [
  ['vintage-radio', 'bass-boost', 'o Rádio Antigo corta os graves que o Bass Boosted aumenta'],
  ['vintage-radio', 'phonk-drive', 'o Rádio Antigo corta os graves e os dois juntos distorcem demais'],
  ['underwater', 'rain', 'debaixo d’água a chuva ficaria nítida por cima da música abafada'],
  ['underwater', 'storm', 'debaixo d’água a tempestade ficaria nítida por cima da música abafada'],
];

export function isSpeedPresetId(value: unknown): value is SpeedPresetId {
  return typeof value === 'string' && (SPEED_PRESET_IDS as readonly string[]).includes(value);
}

export function isAmbiencePresetId(value: unknown): value is AmbiencePresetId {
  return typeof value === 'string' && (AMBIENCE_PRESET_IDS as readonly string[]).includes(value);
}

/** Grupo do ambiente (Timbre, Lugar, Grave, Fita ou Chuva). */
export function getAmbienceGroup(ambienceId: AmbiencePresetId): AmbienceGroup {
  for (const group of AMBIENCE_GROUP_ORDER) {
    if ((AMBIENCE_GROUPS[group] as readonly string[]).includes(ambienceId)) {
      return group;
    }
  }
  throw new RangeError(`Ambiente sem grupo: ${ambienceId}`);
}

export type AmbienceCombination =
  | { readonly ok: true }
  | { readonly ok: false; readonly reason: string };

/** Pode juntar estes dois ambientes? Se não, devolve o motivo para mostrar na tela. */
export function canCombineAmbiences(a: AmbiencePresetId, b: AmbiencePresetId): AmbienceCombination {
  if (a === b) {
    return { ok: false, reason: 'É o mesmo ambiente.' };
  }
  const groupA = getAmbienceGroup(a);
  if (groupA === getAmbienceGroup(b)) {
    return {
      ok: false,
      reason: `${getPresetById(a).shortLabel} e ${getPresetById(b).shortLabel} são do mesmo grupo (${AMBIENCE_GROUP_LABELS[groupA]}): escolha um só.`,
    };
  }
  const blocked = BLOCKED_AMBIENCE_PAIRS.find(
    ([x, y]) => (x === a && y === b) || (x === b && y === a),
  );
  if (blocked) {
    return { ok: false, reason: `Não combina: ${blocked[2]}.` };
  }
  return { ok: true };
}

/** Os dois ambientes na ordem fixa dos grupos (a ordem dos cliques não muda o resultado). */
export function orderAmbiences(
  a: AmbiencePresetId,
  b: AmbiencePresetId,
): [AmbiencePresetId, AmbiencePresetId] {
  const rank = (id: AmbiencePresetId) => AMBIENCE_GROUP_ORDER.indexOf(getAmbienceGroup(id));
  return rank(a) <= rank(b) ? [a, b] : [b, a];
}

export type AmbienceSelectionResult =
  | { readonly ok: true; readonly ids: AmbiencePresetId[] }
  | { readonly ok: false; readonly reason: string };

/**
 * Fase 7: o que acontece ao tocar num chip de ambiente, com até 2 escolhidos.
 * - ativo: desmarca;
 * - mesmo grupo de um escolhido: troca por ele (ex.: Chuva → Tempestade);
 * - outro grupo: soma, se ainda cabe (máximo 2) e o par combina.
 * Devolve a lista nova (na ordem fixa) ou o motivo de não poder. Usado pela extensão, pelo
 * APK e pelo Estúdio, para a regra ser a mesma em todo lugar.
 */
export function toggleAmbienceSelection(
  selected: readonly AmbiencePresetId[],
  ambienceId: AmbiencePresetId,
): AmbienceSelectionResult {
  if (selected.includes(ambienceId)) {
    return { ok: true, ids: selected.filter((id) => id !== ambienceId) };
  }
  const group = getAmbienceGroup(ambienceId);
  const sameGroup = selected.find((id) => getAmbienceGroup(id) === group);
  const others = selected.filter((id) => id !== sameGroup);
  if (sameGroup === undefined && others.length >= 2) {
    return { ok: false, reason: 'Máximo de 2 ambientes: desmarque um para trocar.' };
  }
  for (const other of others) {
    const check = canCombineAmbiences(other, ambienceId);
    if (!check.ok) {
      return { ok: false, reason: check.reason };
    }
  }
  const ids = [...others, ambienceId];
  return { ok: true, ids: ids.length === 2 ? orderAmbiences(ids[0]!, ids[1]!) : ids };
}

export interface AmbienceChipState {
  readonly active: boolean;
  readonly disabled: boolean;
  /** Por que o chip está apagado (para o título/toque), ou `null`. */
  readonly reason: string | null;
}

/** Estado de um chip da fileira "Misturar com ambiente" para os ambientes já escolhidos. */
export function getAmbienceChipStatus(
  selected: readonly AmbiencePresetId[],
  ambienceId: AmbiencePresetId,
): AmbienceChipState {
  if (selected.includes(ambienceId)) {
    return { active: true, disabled: false, reason: null };
  }
  const next = toggleAmbienceSelection(selected, ambienceId);
  return next.ok
    ? { active: false, disabled: false, reason: null }
    : { active: false, disabled: true, reason: next.reason };
}

/** Ambientes misturados nestas configurações (0, 1 ou 2), na ordem fixa dos grupos. */
export function getSelectedAmbiences(settings: AudioSettings): AmbiencePresetId[] {
  if (!isSpeedPresetId(settings.presetId) || !settings.ambienceId) {
    return [];
  }
  return settings.secondAmbienceId
    ? [settings.ambienceId, settings.secondAmbienceId]
    : [settings.ambienceId];
}

/** Todos os pares liberados, já na ordem fixa (51 hoje). */
export function listAllowedAmbiencePairs(): [AmbiencePresetId, AmbiencePresetId][] {
  const pairs: [AmbiencePresetId, AmbiencePresetId][] = [];
  AMBIENCE_PRESET_IDS.forEach((a, i) => {
    for (const b of AMBIENCE_PRESET_IDS.slice(i + 1)) {
      if (canCombineAmbiences(a, b).ok) {
        pairs.push(orderAmbiences(a, b));
      }
    }
  });
  return pairs;
}

function roundTo(value: number, decimals: number): number {
  const factor = 10 ** decimals;
  return Math.round(value * factor) / factor;
}

/** Lista de ambientes da mistura, na ordem fixa; segundo inválido ou bloqueado é ignorado. */
function resolveAmbiences(
  ambienceId: AmbiencePresetId,
  secondAmbienceId: AmbiencePresetId | null | undefined,
): AmbiencePresetId[] {
  if (
    secondAmbienceId === null ||
    secondAmbienceId === undefined ||
    !isAmbiencePresetId(secondAmbienceId) ||
    !canCombineAmbiences(ambienceId, secondAmbienceId).ok
  ) {
    return [ambienceId];
  }
  return orderAmbiences(ambienceId, secondAmbienceId);
}

/**
 * Junta um preset de velocidade (Slowed, Nightcore...) com 1 ou 2 ambientes (Debaixo d'Água,
 * Chuva...). Sem ambiente, devolve o preset de velocidade igual ao de hoje; com `normal`,
 * devolve o primeiro ambiente sozinho, também igual ao de hoje (a mistura dupla só existe com
 * preset de velocidade, que é quando a fileira aparece na tela).
 *
 * Regras: velocidade/tom do preset de velocidade; corte de agudos = o menor (mantém o
 * anti-chiado do Nightcore); corte de graves e saturação = o maior (saturação com teto); um só
 * eco, o mais forte (com teto); graves = o corte de um ambiente que corte, senão o maior (com
 * teto); médios e agudos do primeiro ambiente na ordem fixa (Timbre primeiro); 8D se algum
 * ambiente liga; texturas dos dois.
 */
export function combinePresets(
  speedId: SpeedPresetId | 'normal',
  ambienceId: AmbiencePresetId | null,
  secondAmbienceId: AmbiencePresetId | null = null,
): AudioSettings {
  if (ambienceId === null) {
    return getPresetById(speedId).settings;
  }
  if (speedId === 'normal') {
    return getPresetById(ambienceId).settings;
  }
  return mixAmbienceIntoSettings(getPresetById(speedId).settings, ambienceId, secondAmbienceId);
}

/**
 * Mesma mistura de `combinePresets`, mas partindo de configurações já prontas de um preset de
 * velocidade (ex.: o modo Automático, que ajusta a velocidade pelo BPM). Se a base não for de
 * um preset de velocidade, ela volta sem mudança.
 */
export function mixAmbienceIntoSettings(
  base: AudioSettings,
  ambienceId: AmbiencePresetId,
  secondAmbienceId: AmbiencePresetId | null = null,
): AudioSettings {
  if (!isSpeedPresetId(base.presetId)) {
    return base;
  }
  return mixAmbiencesOnBase(base, resolveAmbiences(ambienceId, secondAmbienceId));
}

/**
 * Etapa 7.7: mistura 1 ou 2 ambientes num **personalizado** de velocidade (Slowed/Nightcore
 * salvo pelo usuário), com as mesmas regras. O resultado continua `presetId: 'custom'`; quem
 * chama guarda de qual personalizado veio, para **Nenhum** voltar exatamente a ele.
 */
export function mixAmbienceIntoCustomSettings(
  customBase: AudioSettings,
  ambienceId: AmbiencePresetId,
  secondAmbienceId: AmbiencePresetId | null = null,
): AudioSettings {
  const base = stripAmbienceTags({ ...customBase, presetId: 'custom', enabled: true });
  return mixAmbiencesOnBase(base, resolveAmbiences(ambienceId, secondAmbienceId));
}

/** Tira as marcas de mistura (o som continua o mesmo; só some o "de onde veio"). */
export function stripAmbienceTags(settings: AudioSettings): AudioSettings {
  const { ambienceId: _a, secondAmbienceId: _b, ...rest } = settings;
  void _a;
  void _b;
  return rest;
}

function mixAmbiencesOnBase(speed: AudioSettings, ids: AmbiencePresetId[]): AudioSettings {
  const ambiences = ids.map((id) => getPresetById(id).settings);
  const lead = ambiences[0]!;

  // Um só eco: o mais forte (empate fica com o ambiente que vem depois)
  const wetOf = (s: AudioSettings) => (s.reverbRoom === 'none' ? 0 : s.reverbWet);
  let reverbSource = speed;
  for (const ambience of ambiences) {
    if (wetOf(ambience) >= wetOf(reverbSource)) {
      reverbSource = ambience;
    }
  }
  const reverbRoom: ReverbRoomType = reverbSource.reverbRoom;
  const reverbWet =
    reverbRoom === 'none'
      ? 0
      : Math.min(COMBINATION_LIMITS.maxReverbWet, Math.max(wetOf(speed), ...ambiences.map(wetOf)));

  const bassCuts = ambiences.map((a) => a.bassBoostDb).filter((db) => db < 0);
  const bassBoostDb =
    bassCuts.length > 0
      ? Math.min(...bassCuts)
      : Math.min(
          COMBINATION_LIMITS.maxBassBoostDb,
          Math.max(speed.bassBoostDb, ...ambiences.map((a) => a.bassBoostDb)),
        );

  // 8D: de um ambiente que liga; senão mantém o da base (personalizado com 8D) ou o do primeiro
  const panSource =
    ambiences.find((a) => a.pan8dEnabled) ?? (speed.pan8dEnabled ? speed : lead);

  return {
    presetId: speed.presetId,
    enabled: true,
    speed: speed.speed,
    preservePitch: speed.preservePitch,
    pitchSemitones: speed.pitchSemitones,
    reverbRoom,
    reverbWet: roundTo(reverbWet, 2),
    bassBoostDb: roundTo(bassBoostDb, 1),
    midGainDb: lead.midGainDb,
    trebleGainDb: lead.trebleGainDb,
    highPassHz: Math.max(speed.highPassHz, ...ambiences.map((a) => a.highPassHz)),
    lowPassHz: Math.min(speed.lowPassHz, ...ambiences.map((a) => a.lowPassHz)),
    saturation: Math.min(
      COMBINATION_LIMITS.maxSaturation,
      Math.max(speed.saturation, ...ambiences.map((a) => a.saturation)),
    ),
    pan8dEnabled: panSource.pan8dEnabled,
    pan8dRateHz: panSource.pan8dRateHz,
    ambienceId: ids[0]!,
    ...(ids[1] !== undefined ? { secondAmbienceId: ids[1] } : {}),
    // Etapa 6.4: fita e chuva vêm dos ambientes (e de um personalizado que já tenha textura)
    ...pickTextureFields([speed, ...ambiences]),
  };
}

/**
 * Fase 8 (Bolha): 1 ou 2 ambientes **sem preset de velocidade** (sobre Normal, 1,0×), com as
 * mesmas regras, grupos e bloqueios da Fase 7. 1 ambiente = o ambiente sozinho, como hoje; par
 * que não combina fica só com o primeiro. Sobre outros apps a Bolha só aplica eco e equalização.
 */
export function combineAmbiencesForBubble(
  ambienceId: AmbiencePresetId,
  secondAmbienceId: AmbiencePresetId | null = null,
): AudioSettings {
  const ids = resolveAmbiences(ambienceId, secondAmbienceId);
  if (ids.length === 1) {
    return getPresetById(ambienceId).settings;
  }
  return mixAmbiencesOnBase(getPresetById('normal').settings, ids);
}

/** Nome da mistura da Bolha, ex.: "Bass Boosted + Chuva" (na ordem fixa dos grupos). */
export function bubbleAmbienceLabel(
  ambienceId: AmbiencePresetId,
  secondAmbienceId: AmbiencePresetId | null = null,
): string {
  return resolveAmbiences(ambienceId, secondAmbienceId)
    .map((id) => getPresetById(id).shortLabel)
    .join(' + ');
}

/** Nome para mostrar, ex.: "Nightcore + Debaixo d'Água" ou "Slowed + Bass Boosted + Chuva". */
export function combinedPresetLabel(
  speedId: SpeedPresetId | 'normal',
  ambienceId: AmbiencePresetId | null,
  secondAmbienceId: AmbiencePresetId | null = null,
): string {
  if (ambienceId === null) {
    return getPresetById(speedId).shortLabel;
  }
  if (speedId === 'normal') {
    return getPresetById(ambienceId).shortLabel;
  }
  const names = resolveAmbiences(ambienceId, secondAmbienceId).map(
    (id) => getPresetById(id).shortLabel,
  );
  return [getPresetById(speedId).shortLabel, ...names].join(' + ');
}

function pickTextureFields(sources: readonly AudioSettings[]): Partial<AudioSettings> {
  const out: Partial<AudioSettings> = {};
  for (const field of TEXTURE_FIELDS) {
    const value = Math.max(0, ...sources.map((s) => s[field] ?? 0));
    if (value > 0) {
      out[field] = value;
    }
  }
  return out;
}

/** Uma mistura pronta (velocidade + ambientes), para conferir a paridade com o Python. */
export interface PresetCombinationEntry {
  readonly speedId: SpeedPresetId | 'normal';
  readonly ambienceId: AmbiencePresetId | null;
  readonly label: string;
  readonly settings: AudioSettings;
}

export interface PresetPairCombinationEntry {
  readonly speedId: SpeedPresetId;
  readonly ambienceId: AmbiencePresetId;
  readonly secondAmbienceId: AmbiencePresetId;
  readonly label: string;
  readonly settings: AudioSettings;
}

/**
 * Todas as misturas de 1 ambiente (Normal e cada preset de velocidade × nenhum ou cada
 * ambiente). Gera `schema/preset-combinations.json` (paridade com o Python).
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

/**
 * Fase 7: todas as misturas de 2 ambientes (cada preset de velocidade × cada par liberado).
 * Gera `schema/preset-pair-combinations.json` (paridade com o Python na Etapa 7.1).
 */
export function buildPresetPairCombinations(): PresetPairCombinationEntry[] {
  const entries: PresetPairCombinationEntry[] = [];
  for (const speedId of SPEED_PRESET_IDS) {
    for (const [ambienceId, secondAmbienceId] of listAllowedAmbiencePairs()) {
      entries.push({
        speedId,
        ambienceId,
        secondAmbienceId,
        label: combinedPresetLabel(speedId, ambienceId, secondAmbienceId),
        settings: combinePresets(speedId, ambienceId, secondAmbienceId),
      });
    }
  }
  return entries;
}

/** Regras e misturas da Bolha (Fase 8), para o teste de paridade do Kotlin. */
export interface BubbleAmbienceRules {
  readonly groupOrder: readonly AmbienceGroup[];
  readonly groups: Record<AmbiencePresetId, AmbienceGroup>;
  readonly pairs: readonly {
    readonly a: AmbiencePresetId;
    readonly b: AmbiencePresetId;
    readonly ok: boolean;
    readonly reason: string | null;
    readonly ordered: readonly [AmbiencePresetId, AmbiencePresetId];
  }[];
  /** Etapa 8.1: cada toque num chip a partir de 0, 1 ou 2 já escolhidos (regra única). */
  readonly toggles: readonly {
    readonly selected: readonly AmbiencePresetId[];
    readonly tap: AmbiencePresetId;
    readonly ok: boolean;
    readonly ids: readonly AmbiencePresetId[] | null;
    readonly reason: string | null;
  }[];
  readonly mixes: readonly {
    readonly ambienceId: AmbiencePresetId;
    readonly secondAmbienceId: AmbiencePresetId | null;
    readonly label: string;
    readonly settings: AudioSettings;
  }[];
}

/**
 * Gera `schema/bubble-ambience-mixes.json`: grupos, todos os 66 pares (com o motivo do
 * bloqueio), os toques nos chips e as 12 + 51 misturas sobre Normal que o motor da Bolha
 * (Kotlin) precisa repetir.
 */
export function buildBubbleAmbienceRules(): BubbleAmbienceRules {
  const groups = Object.fromEntries(
    AMBIENCE_PRESET_IDS.map((id) => [id, getAmbienceGroup(id)]),
  ) as Record<AmbiencePresetId, AmbienceGroup>;
  const pairs: BubbleAmbienceRules['pairs'][number][] = [];
  AMBIENCE_PRESET_IDS.forEach((a, i) => {
    for (const b of AMBIENCE_PRESET_IDS.slice(i + 1)) {
      const check = canCombineAmbiences(a, b);
      pairs.push({
        a,
        b,
        ok: check.ok,
        reason: check.ok ? null : check.reason,
        ordered: orderAmbiences(a, b),
      });
    }
  });
  const mixes: BubbleAmbienceRules['mixes'][number][] = [
    ...AMBIENCE_PRESET_IDS.map((id) => ({
      ambienceId: id,
      secondAmbienceId: null,
      label: bubbleAmbienceLabel(id),
      settings: combineAmbiencesForBubble(id),
    })),
    ...listAllowedAmbiencePairs().map(([a, b]) => ({
      ambienceId: a,
      secondAmbienceId: b,
      label: bubbleAmbienceLabel(a, b),
      settings: combineAmbiencesForBubble(a, b),
    })),
  ];
  const selections: AmbiencePresetId[][] = [
    [],
    ...AMBIENCE_PRESET_IDS.map((id) => [id]),
    ...listAllowedAmbiencePairs(),
  ];
  const toggles: BubbleAmbienceRules['toggles'][number][] = selections.flatMap((selected) =>
    AMBIENCE_PRESET_IDS.map((tap) => {
      const result = toggleAmbienceSelection(selected, tap);
      return {
        selected,
        tap,
        ok: result.ok,
        ids: result.ok ? result.ids : null,
        reason: result.ok ? null : result.reason,
      };
    }),
  );
  return { groupOrder: AMBIENCE_GROUP_ORDER, groups, pairs, toggles, mixes };
}
