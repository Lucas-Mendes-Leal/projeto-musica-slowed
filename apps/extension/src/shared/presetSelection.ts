import {
  combineAmbiencesForBubble,
  combinePresets,
  combinedPresetLabel,
  getAmbienceChipStatus,
  getCustomSelectedAmbiences,
  getPresetById,
  getSelectedAmbiences,
  isAmbiencePresetId,
  isSpeedCustomPreset,
  isSpeedPresetId,
  toggleAmbienceSelection,
  toggleCustomAmbience,
  type AmbienceChipState,
  type AmbiencePresetId,
  type AudioSettings,
  type CustomPreset,
  type OfficialPresetId,
} from '@slowcore/audio-presets';

/**
 * Fase 6: escolher um preset na grade. Trocar de velocidade (Slowed → Nightcore) mantém o
 * ambiente misturado; qualquer outro preset (ambiente, Normal) entra sozinho, como antes.
 * Usado pelo popup, pela gaveta flutuante (navegador e APK) e pelo Arquivo Local.
 */
export function selectPresetKeepingAmbience(
  current: AudioSettings,
  presetId: OfficialPresetId,
): AudioSettings {
  const keptAmbience = current.enabled ? current.ambienceId ?? null : null;
  if (keptAmbience !== null && isSpeedPresetId(presetId)) {
    return combinePresets(presetId, keptAmbience, current.secondAmbienceId ?? null);
  }
  return getPresetById(presetId).settings;
}

/**
 * Etapa 7.7: base da mistura quando um **personalizado salvo de Slowed/Nightcore** está ativo
 * (e ainda não foi mexido à mão). `null` = não há personalizado que receba ambiente.
 */
export function mixBaseForCustom(
  current: AudioSettings,
  customPreset: CustomPreset | null | undefined,
): AudioSettings | null {
  if (!customPreset || current.presetId !== 'custom' || !isSpeedCustomPreset(customPreset)) {
    return null;
  }
  return getCustomSelectedAmbiences(current, customPreset.settings) === null
    ? null
    : customPreset.settings;
}

/** Mostra a fileira "Misturar com ambiente": preset de velocidade ou personalizado de velocidade. */
export function canMixAmbiences(
  current: AudioSettings,
  customBase: AudioSettings | null = null,
): boolean {
  return (
    current.enabled &&
    (isSpeedPresetId(current.presetId) || (current.presetId === 'custom' && customBase !== null))
  );
}

/** Ambientes misturados agora (0, 1 ou 2), na ordem fixa dos grupos. */
export function currentAmbiences(
  current: AudioSettings,
  customBase: AudioSettings | null = null,
): AmbiencePresetId[] {
  if (!current.enabled) {
    return [];
  }
  if (current.presetId === 'custom') {
    return customBase ? getCustomSelectedAmbiences(current, customBase) ?? [] : [];
  }
  return getSelectedAmbiences(current);
}

export type { AmbienceChipState };

/** Estado de cada chip da fileira "Misturar com ambiente" (regra única do pacote). */
export function getAmbienceChipState(
  current: AudioSettings,
  ambienceId: AmbiencePresetId,
  customBase: AudioSettings | null = null,
): AmbienceChipState {
  return getAmbienceChipStatus(currentAmbiences(current, customBase), ambienceId);
}

/**
 * Fase 7: tocar num chip da fileira (multisseleção de até 2). `null` = **Nenhum** (limpa os
 * dois). Vale com um preset de velocidade ativo ou, desde a Etapa 7.7, com um personalizado
 * de velocidade (`customBase`), e aí **Nenhum** volta exatamente ao personalizado. Chip
 * bloqueado ou fora disso devolve `null` (nada muda).
 */
export function toggleAmbienceForCurrent(
  current: AudioSettings,
  ambienceId: AmbiencePresetId | null,
  customBase: AudioSettings | null = null,
): AudioSettings | null {
  if (!current.enabled) {
    return null;
  }
  if (current.presetId === 'custom') {
    return customBase ? toggleCustomAmbience(current, customBase, ambienceId) : null;
  }
  if (!isSpeedPresetId(current.presetId)) {
    return null;
  }
  if (ambienceId === null) {
    return combinePresets(current.presetId, null);
  }
  const next = toggleAmbienceSelection(currentAmbiences(current), ambienceId);
  if (!next.ok) {
    return null;
  }
  return combinePresets(current.presetId, next.ids[0] ?? null, next.ids[1] ?? null);
}

/**
 * Ambientes tocando **sem velocidade**: um ambiente sozinho (ex.: Lo-Fi Vinil) ou Normal com
 * 1 ou 2 ambientes (`combineAmbiencesForBubble`), como na Bolha de outros apps.
 */
export function ambiencesWithoutSpeed(current: AudioSettings): AmbiencePresetId[] {
  if (!current.enabled) {
    return [];
  }
  if (current.presetId !== 'custom' && isAmbiencePresetId(current.presetId)) {
    return [current.presetId];
  }
  if (current.presetId === 'normal' && current.ambienceId) {
    return current.secondAmbienceId
      ? [current.ambienceId, current.secondAmbienceId]
      : [current.ambienceId];
  }
  return [];
}

/**
 * Bolha da música do app: tocar num ambiente quando **não há velocidade** (Normal, efeito
 * desligado ou só ambientes). Liga, troca ou tira até 2 ambientes, com as mesmas regras de
 * grupo e de par. Com velocidade ou personalizado devolve `null`: vale `toggleAmbienceForCurrent`.
 */
export function toggleAmbienceWithoutSpeed(
  current: AudioSettings,
  ambienceId: AmbiencePresetId | null,
): AudioSettings | null {
  if (current.enabled && (current.presetId === 'custom' || isSpeedPresetId(current.presetId))) {
    return null;
  }
  if (ambienceId === null) {
    return getPresetById('normal').settings;
  }
  const next = toggleAmbienceSelection(ambiencesWithoutSpeed(current), ambienceId);
  if (!next.ok) {
    return null;
  }
  const [first, second] = next.ids;
  return first === undefined
    ? getPresetById('normal').settings
    : combineAmbiencesForBubble(first, second ?? null);
}

/**
 * Bolha da música do app: escolher velocidade sem perder os ambientes. Normal com ambientes
 * fica **só com os ambientes**; uma velocidade escolhida sobre "só ambientes" mistura os dois.
 * `null` = nada a mudar aqui (vale a regra de sempre, `selectPresetKeepingAmbience`).
 */
export function selectPresetForBubble(
  current: AudioSettings,
  presetId: OfficialPresetId,
  customBase: AudioSettings | null = null,
): AudioSettings | null {
  const withoutSpeed = ambiencesWithoutSpeed(current);
  const kept = withoutSpeed.length > 0 ? withoutSpeed : currentAmbiences(current, customBase);
  const [first, second] = kept;
  if (first === undefined) {
    return null;
  }
  if (presetId === 'normal') {
    return combineAmbiencesForBubble(first, second ?? null);
  }
  if (isSpeedPresetId(presetId) && withoutSpeed.length > 0) {
    return combinePresets(presetId, first, second ?? null);
  }
  return null;
}

/**
 * Nome da mistura para o selo, ex.: "Slowed + Bass Boosted + Chuva" ou, num personalizado,
 * "Meu Slowed + Chuva". Vazio quando não há ambiente misturado.
 */
export function mixLabelForCurrent(
  current: AudioSettings,
  customName: string | null = null,
  customBase: AudioSettings | null = null,
): string {
  const ids = currentAmbiences(current, customBase);
  if (ids.length === 0) {
    return '';
  }
  if (current.presetId === 'custom') {
    return [customName ?? 'Personalizado', ...ids.map((id) => getPresetById(id).shortLabel)].join(
      ' + ',
    );
  }
  return isSpeedPresetId(current.presetId)
    ? combinedPresetLabel(current.presetId, ids[0] ?? null, ids[1] ?? null)
    : '';
}
