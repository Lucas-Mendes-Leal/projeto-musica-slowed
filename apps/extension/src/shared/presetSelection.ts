import {
  combinePresets,
  combinedPresetLabel,
  getAmbienceChipStatus,
  getCustomSelectedAmbiences,
  getPresetById,
  getSelectedAmbiences,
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
