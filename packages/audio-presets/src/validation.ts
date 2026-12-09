import { clampAudioSettings } from './autoBpm.js';
import {
  mixAmbienceIntoCustomSettings,
  stripAmbienceTags,
  toggleAmbienceSelection,
} from './presets.js';
import {
  APP_IDENTIFIER,
  CUSTOM_PRESET_FAMILIES,
  SCHEMA_VERSION,
  type AmbiencePresetId,
  type AudioSettings,
  type CustomPreset,
  type CustomPresetFamily,
  type PresetExportEnvelope,
} from './types.js';

export function isCustomPresetFamily(value: unknown): value is CustomPresetFamily {
  return (
    typeof value === 'string' &&
    (CUSTOM_PRESET_FAMILIES as readonly string[]).includes(value)
  );
}

export function inferCustomPresetFamily(
  settings: Pick<AudioSettings, 'speed'>,
): CustomPresetFamily {
  if (settings.speed < 0.96) {
    return 'slowed';
  }
  if (settings.speed > 1.04) {
    return 'nightcore';
  }
  return 'atmospheric';
}

export function resolveCustomPresetFamily(
  preset: Pick<CustomPreset, 'family' | 'settings'>,
): CustomPresetFamily {
  if (isCustomPresetFamily(preset.family)) {
    return preset.family;
  }
  return inferCustomPresetFamily(preset.settings);
}

/** Etapa 7.7: personalizado da família Slowed ou Nightcore (o único que recebe ambiente). */
export function isSpeedCustomPreset(preset: Pick<CustomPreset, 'family' | 'settings'>): boolean {
  const family = resolveCustomPresetFamily(preset);
  return family === 'slowed' || family === 'nightcore';
}

/** Etapa 7.7: o personalizado puro (sem marcas de mistura), pronto para tocar. */
export function customBaseSettings(customBase: AudioSettings): AudioSettings {
  return clampAudioSettings(
    stripAmbienceTags({ ...customBase, presetId: 'custom', enabled: true }),
  );
}

/**
 * Etapa 7.7: ambientes misturados agora num personalizado de velocidade. `[]` = o personalizado
 * puro; `null` = o som não bate com o personalizado (+ marcas), ou seja, foi mexido à mão, e a
 * fileira de mistura não vale.
 */
export function getCustomSelectedAmbiences(
  current: AudioSettings,
  customBase: AudioSettings,
): AmbiencePresetId[] | null {
  if (!current.enabled || current.presetId !== 'custom') {
    return null;
  }
  const first = current.ambienceId ?? null;
  const second = first !== null ? current.secondAmbienceId ?? null : null;
  const expected =
    first === null
      ? customBaseSettings(customBase)
      : clampAudioSettings(mixAmbienceIntoCustomSettings(customBase, first, second));
  if (!areAudioSettingsEqual(current, expected)) {
    return null;
  }
  return first === null ? [] : second === null ? [first] : [first, second];
}

/**
 * Etapa 7.7: tocar num chip com um personalizado de velocidade ativo. `null` em `ambienceId` =
 * **Nenhum** (volta exatamente ao personalizado). Devolve `null` quando nada muda (chip
 * recusado ou personalizado mexido à mão).
 */
export function toggleCustomAmbience(
  current: AudioSettings,
  customBase: AudioSettings,
  ambienceId: AmbiencePresetId | null,
): AudioSettings | null {
  const selected = getCustomSelectedAmbiences(current, customBase);
  if (selected === null) {
    return null;
  }
  if (ambienceId === null) {
    return customBaseSettings(customBase);
  }
  const next = toggleAmbienceSelection(selected, ambienceId);
  if (!next.ok) {
    return null;
  }
  const [first, second] = next.ids;
  return first === undefined
    ? customBaseSettings(customBase)
    : clampAudioSettings(mixAmbienceIntoCustomSettings(customBase, first, second ?? null));
}

export function areAudioSettingsEqual(
  left: AudioSettings,
  right: AudioSettings,
): boolean {
  const numEqual = (a: number, b: number) => Math.abs(a - b) <= 1e-4;
  return (
    left.presetId === right.presetId &&
    left.enabled === right.enabled &&
    numEqual(left.speed, right.speed) &&
    left.preservePitch === right.preservePitch &&
    numEqual(left.pitchSemitones, right.pitchSemitones) &&
    left.reverbRoom === right.reverbRoom &&
    numEqual(left.reverbWet, right.reverbWet) &&
    numEqual(left.bassBoostDb, right.bassBoostDb) &&
    numEqual(left.midGainDb, right.midGainDb) &&
    numEqual(left.trebleGainDb, right.trebleGainDb) &&
    numEqual(left.highPassHz, right.highPassHz) &&
    numEqual(left.lowPassHz, right.lowPassHz) &&
    numEqual(left.saturation, right.saturation) &&
    left.pan8dEnabled === right.pan8dEnabled &&
    numEqual(left.pan8dRateHz, right.pan8dRateHz) &&
    (left.ambienceId ?? null) === (right.ambienceId ?? null) &&
    (left.secondAmbienceId ?? null) === (right.secondAmbienceId ?? null) &&
    numEqual(left.wowFlutter ?? 0, right.wowFlutter ?? 0) &&
    numEqual(left.tapeHiss ?? 0, right.tapeHiss ?? 0) &&
    numEqual(left.rainLevel ?? 0, right.rainLevel ?? 0) &&
    numEqual(left.stormLevel ?? 0, right.stormLevel ?? 0)
  );
}

export class PresetValidationError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'PresetValidationError';
  }
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function validateIsoTimestamp(raw: unknown, fallback?: string): string {
  if (raw === undefined && fallback) {
    return fallback;
  }
  if (typeof raw !== 'string' || raw.trim().length === 0 || Number.isNaN(Date.parse(raw))) {
    throw new PresetValidationError('Data do preset inválida; esperado formato ISO 8601.');
  }
  return new Date(raw).toISOString();
}

function normalizeCustomPreset(
  raw: unknown,
  index: number,
  fallbackTimestamp: string,
): CustomPreset {
  if (!isPlainObject(raw)) {
    throw new PresetValidationError(`Preset na posição ${index} deve ser um objeto.`);
  }

  if (typeof raw.id !== 'string' || raw.id.trim().length === 0) {
    throw new PresetValidationError(`Preset na posição ${index} precisa ter um "id" válido.`);
  }

  if (typeof raw.name !== 'string') {
    throw new PresetValidationError(`Preset na posição ${index} precisa ter um "name" em texto.`);
  }

  const trimmedName = raw.name.trim();
  if (trimmedName.length < 1 || trimmedName.length > 60) {
    throw new PresetValidationError(
      `O nome do preset "${trimmedName || `#${index}`}" deve ter entre 1 e 60 caracteres.`,
    );
  }

  if (!isPlainObject(raw.settings)) {
    throw new PresetValidationError(
      `Preset "${trimmedName}" não possui um objeto "settings" válido.`,
    );
  }

  const createdAt = validateIsoTimestamp(raw.createdAt, fallbackTimestamp);
  let family: CustomPresetFamily | undefined;
  if (raw.family !== undefined && raw.family !== null) {
    if (!isCustomPresetFamily(raw.family)) {
      throw new PresetValidationError(
        `Categoria "${String(raw.family)}" inválida no preset "${trimmedName}".`,
      );
    }
    family = raw.family;
  }

  return {
    id: raw.id.trim(),
    name: trimmedName,
    ...(family !== undefined ? { family } : {}),
    createdAt,
    settings: clampAudioSettings(raw.settings as Partial<AudioSettings>),
  };
}

export function serializePresetJson(
  input: CustomPreset | readonly CustomPreset[],
  exportedAt?: string,
): string {
  const list = Array.isArray(input) ? input : [input];
  if (list.length === 0) {
    throw new PresetValidationError('É necessário informar pelo menos um preset para exportar.');
  }

  const exportTimestamp = validateIsoTimestamp(exportedAt, new Date().toISOString());
  const normalizedPresets = list.map((preset, index) =>
    normalizeCustomPreset(preset, index, exportTimestamp),
  );

  const envelope: PresetExportEnvelope = {
    schemaVersion: SCHEMA_VERSION,
    app: APP_IDENTIFIER,
    exportedAt: exportTimestamp,
    presets: normalizedPresets,
  };

  return JSON.stringify(envelope, null, 2);
}

export function parsePresetJson(raw: string): PresetExportEnvelope {
  if (typeof raw !== 'string' || raw.trim().length === 0) {
    throw new PresetValidationError('O conteúdo JSON de presets está vazio.');
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new PresetValidationError('Arquivo JSON inválido ou malformado.');
  }

  if (!isPlainObject(parsed)) {
    throw new PresetValidationError('O arquivo de presets deve conter um objeto JSON na raiz.');
  }

  if (parsed.schemaVersion !== SCHEMA_VERSION) {
    throw new PresetValidationError(
      `Versão de schema não suportada (${String(parsed.schemaVersion)}). Esperado: ${SCHEMA_VERSION}.`,
    );
  }

  if (parsed.app !== APP_IDENTIFIER) {
    throw new PresetValidationError(
      `Origem de arquivo inválida ("${String(parsed.app)}"). Esperado: "${APP_IDENTIFIER}".`,
    );
  }

  if (!Array.isArray(parsed.presets) || parsed.presets.length === 0) {
    throw new PresetValidationError('O arquivo não contém nenhum preset na lista "presets".');
  }

  const nowIso = new Date().toISOString();
  const exportedAt = validateIsoTimestamp(parsed.exportedAt, nowIso);
  const presets = parsed.presets.map((item, index) =>
    normalizeCustomPreset(item, index, exportedAt),
  );

  return {
    schemaVersion: SCHEMA_VERSION,
    app: APP_IDENTIFIER,
    exportedAt,
    presets,
  };
}
