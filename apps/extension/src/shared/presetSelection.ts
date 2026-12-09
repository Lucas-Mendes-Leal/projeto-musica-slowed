import {
  combinePresets,
  getAmbienceChipStatus,
  getPresetById,
  getSelectedAmbiences,
  toggleAmbienceSelection,
  isSpeedPresetId,
  type AmbienceChipState,
  type AmbiencePresetId,
  type AudioSettings,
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

/** Ambientes misturados agora (0, 1 ou 2), na ordem fixa dos grupos. */
export function currentAmbiences(current: AudioSettings): AmbiencePresetId[] {
  return current.enabled ? getSelectedAmbiences(current) : [];
}

export type { AmbienceChipState };

/** Estado de cada chip da fileira "Misturar com ambiente" (regra única do pacote). */
export function getAmbienceChipState(
  current: AudioSettings,
  ambienceId: AmbiencePresetId,
): AmbienceChipState {
  return getAmbienceChipStatus(currentAmbiences(current), ambienceId);
}

/**
 * Fase 7: tocar num chip da fileira (multisseleção de até 2). `null` = **Nenhum** (limpa os
 * dois). Só vale com um preset de velocidade ativo; chip bloqueado ou fora disso devolve
 * `null` (nada muda).
 */
export function toggleAmbienceForCurrent(
  current: AudioSettings,
  ambienceId: AmbiencePresetId | null,
): AudioSettings | null {
  if (!current.enabled || !isSpeedPresetId(current.presetId)) {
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
