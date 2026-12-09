import {
  combinePresets,
  getPresetById,
  isSpeedPresetId,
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
    return combinePresets(presetId, keptAmbience);
  }
  return getPresetById(presetId).settings;
}

/**
 * Fase 6: escolher um chip da fileira "Misturar com ambiente". Só vale com um preset de
 * velocidade ativo; fora disso devolve `null` (nada muda).
 */
export function selectAmbienceForCurrent(
  current: AudioSettings,
  ambienceId: AmbiencePresetId | null,
): AudioSettings | null {
  if (!current.enabled || !isSpeedPresetId(current.presetId)) {
    return null;
  }
  return combinePresets(current.presetId, ambienceId);
}
