import {
  canCombineAmbiences,
  combinePresets,
  getAmbienceGroup,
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
    return combinePresets(presetId, keptAmbience, current.secondAmbienceId ?? null);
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

/** Ambientes misturados agora (0, 1 ou 2), na ordem fixa dos grupos. */
export function currentAmbiences(current: AudioSettings): AmbiencePresetId[] {
  if (!current.enabled || !isSpeedPresetId(current.presetId) || !current.ambienceId) {
    return [];
  }
  return current.secondAmbienceId
    ? [current.ambienceId, current.secondAmbienceId]
    : [current.ambienceId];
}

export interface AmbienceChipState {
  readonly active: boolean;
  readonly disabled: boolean;
  /** Por que o chip está apagado (para o título/toque), ou `null`. */
  readonly reason: string | null;
}

/**
 * Fase 7: o que acontece ao tocar neste chip, com até 2 ambientes escolhidos.
 * - ativo: toca de novo e desmarca;
 * - mesmo grupo de um escolhido: troca por ele (ex.: Chuva → Tempestade);
 * - outro grupo: soma, se ainda cabe (máximo 2) e o par combina.
 * Devolve a lista nova (na ordem fixa) ou o motivo de não poder.
 */
function nextAmbiences(
  selected: readonly AmbiencePresetId[],
  ambienceId: AmbiencePresetId,
): { readonly ok: true; readonly ids: AmbiencePresetId[] } | { readonly ok: false; readonly reason: string } {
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
  return { ok: true, ids: [...others, ambienceId] };
}

/** Estado de cada chip da fileira "Misturar com ambiente" (ativo, apagado e motivo). */
export function getAmbienceChipState(
  current: AudioSettings,
  ambienceId: AmbiencePresetId,
): AmbienceChipState {
  const selected = currentAmbiences(current);
  if (selected.includes(ambienceId)) {
    return { active: true, disabled: false, reason: null };
  }
  const next = nextAmbiences(selected, ambienceId);
  return next.ok
    ? { active: false, disabled: false, reason: null }
    : { active: false, disabled: true, reason: next.reason };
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
  const next = nextAmbiences(currentAmbiences(current), ambienceId);
  if (!next.ok) {
    return null;
  }
  return combinePresets(current.presetId, next.ids[0] ?? null, next.ids[1] ?? null);
}
