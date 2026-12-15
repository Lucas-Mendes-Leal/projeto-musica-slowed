import {
  AMBIENCE_PRESET_IDS,
  OFFICIAL_PRESETS,
  getAmbienceChipStatus,
  getPresetById,
  isAmbiencePresetId,
  isSpeedCustomPreset,
  isSpeedPresetId,
  toggleAmbienceSelection,
  type AmbiencePresetId,
  type CustomPreset,
  type OfficialPresetId,
} from '@slowcore/audio-presets';
import type { PlaylistEffectConfig } from '../../android/androidBridge';

export interface PlaylistEffectPickerProps {
  readonly value: PlaylistEffectConfig | null;
  readonly customPresets: readonly CustomPreset[];
  onChange(next: PlaylistEffectConfig | null): void;
}

/** Monta o texto curto do efeito salvo na playlist (oficial, mistura ou personalizado). */
export function formatPlaylistEffectBadge(
  effect: PlaylistEffectConfig | null,
  customPresets: readonly CustomPreset[] = [],
): string | null {
  if (!effect) return null;
  const ambienceLabels = effect.ambiences.map((id) => getPresetById(id).shortLabel);
  if (effect.presetId === 'normal' && ambienceLabels.length > 0) {
    return ambienceLabels.join(' + ');
  }
  const base =
    effect.presetId === 'custom'
      ? customPresets.find((preset) => preset.id === effect.customPresetId)?.name ??
        'Personalizado'
      : getPresetById(effect.presetId).shortLabel;
  if (effect.ambiences.length === 0) {
    return base;
  }
  return [base, ...ambienceLabels].join(' + ');
}

function canAcceptAmbiences(
  effect: PlaylistEffectConfig | null,
  customPresets: readonly CustomPreset[],
): boolean {
  if (!effect) return true;
  if (effect.presetId === 'custom') {
    const matched = customPresets.find((preset) => preset.id === effect.customPresetId);
    return matched ? isSpeedCustomPreset(matched) : false;
  }
  return (
    effect.presetId === 'normal' ||
    isSpeedPresetId(effect.presetId) ||
    isAmbiencePresetId(effect.presetId)
  );
}

/** Seletor completo de efeito por playlist: oficial, até 2 ambientes ou personalizado salvo. */
export function PlaylistEffectPicker({
  value,
  customPresets,
  onChange,
}: PlaylistEffectPickerProps) {
  const speedPresets = OFFICIAL_PRESETS.filter((preset) =>
    isSpeedPresetId(preset.id as OfficialPresetId),
  );
  const ambienceAndNeutralPresets = OFFICIAL_PRESETS.filter(
    (preset) => !isSpeedPresetId(preset.id as OfficialPresetId),
  );

  const supportsAmbiences = canAcceptAmbiences(value, customPresets);
  const currentAmbiences: readonly AmbiencePresetId[] = supportsAmbiences
    ? value?.ambiences.length
      ? value.ambiences
      : value && value.presetId !== 'custom' && isAmbiencePresetId(value.presetId)
        ? [value.presetId]
        : []
    : [];

  function handlePickOfficial(presetId: OfficialPresetId) {
    const ambiences =
      presetId === 'normal' || isSpeedPresetId(presetId) ? [...currentAmbiences] : [];
    onChange({ presetId, ambiences });
  }

  function handlePickCustom(preset: CustomPreset) {
    const ambiences = isSpeedCustomPreset(preset) ? [...currentAmbiences] : [];
    onChange({
      presetId: 'custom',
      customPresetId: preset.id,
      ambiences,
    });
  }

  function handleToggleAmbience(ambienceId: AmbiencePresetId | null) {
    if (!supportsAmbiences) return;
    if (ambienceId === null) {
      if (value) onChange({ ...value, ambiences: [] });
      return;
    }
    const result = toggleAmbienceSelection(currentAmbiences, ambienceId);
    if (!result.ok) return;
    const currentValue = value ?? { presetId: 'normal' as const, ambiences: [] };
    const presetId =
      currentValue.presetId !== 'custom' && isAmbiencePresetId(currentValue.presetId)
        ? 'normal'
        : currentValue.presetId;
    onChange({ ...currentValue, presetId, ambiences: result.ids });
  }

  return (
    <div
      className="space-y-3 rounded-xl border border-studio-border bg-studio-bg/70 p-3"
      aria-label="Seletor de efeito da playlist"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-xs font-semibold text-gray-200">Efeito ao tocar esta playlist</p>
        <button
          type="button"
          aria-pressed={value === null}
          onClick={() => onChange(null)}
          className={`min-h-[40px] rounded-xl border px-3 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
            value === null
              ? 'border-violet-400 bg-violet-600 text-white'
              : 'border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60'
          }`}
        >
          Usar efeito atual
        </button>
      </div>

      <div>
        <p className="mb-1.5 text-[11px] font-medium uppercase tracking-wider text-gray-400">
          Velocidade e clima
        </p>
        <div className="flex flex-wrap gap-1.5" role="group" aria-label="Presets de velocidade">
          {speedPresets.map((preset) => {
            const presetId = preset.id as OfficialPresetId;
            const selected = value?.presetId === presetId;
            return (
              <button
                key={preset.id}
                type="button"
                aria-pressed={selected}
                onClick={() => handlePickOfficial(presetId)}
                className={`min-h-[40px] rounded-xl border px-2.5 text-xs font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                  selected
                    ? 'border-violet-400 bg-violet-600/25 text-violet-100'
                    : 'border-studio-border bg-studio-card text-gray-300 hover:border-violet-500/60'
                }`}
              >
                {preset.shortLabel}
              </button>
            );
          })}
        </div>
      </div>

      <div>
        <p className="mb-1.5 text-[11px] font-medium uppercase tracking-wider text-gray-400">
          Normal e ambientes puros
        </p>
        <div className="flex flex-wrap gap-1.5" role="group" aria-label="Presets puros">
          {ambienceAndNeutralPresets.map((preset) => {
            const presetId = preset.id as OfficialPresetId;
            const selected = value?.presetId === presetId;
            return (
              <button
                key={preset.id}
                type="button"
                aria-pressed={selected}
                onClick={() => handlePickOfficial(presetId)}
                className={`min-h-[40px] rounded-xl border px-2.5 text-xs font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                  selected
                    ? 'border-violet-400 bg-violet-600/25 text-violet-100'
                    : 'border-studio-border bg-studio-card text-gray-300 hover:border-violet-500/60'
                }`}
              >
                {preset.shortLabel}
              </button>
            );
          })}
        </div>
      </div>

      {customPresets.length > 0 && (
        <div>
          <p className="mb-1.5 text-[11px] font-medium uppercase tracking-wider text-gray-400">
            Seus presets personalizados
          </p>
          <div className="flex flex-wrap gap-1.5" role="group" aria-label="Presets personalizados">
            {customPresets.map((preset) => {
              const selected =
                value?.presetId === 'custom' && value.customPresetId === preset.id;
              return (
                <button
                  key={preset.id}
                  type="button"
                  aria-pressed={selected}
                  onClick={() => handlePickCustom(preset)}
                  className={`min-h-[40px] rounded-xl border px-2.5 text-xs font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 ${
                    selected
                      ? 'border-cyan-400 bg-cyan-500/20 text-cyan-100'
                      : 'border-studio-border bg-studio-card text-gray-300 hover:border-cyan-400/60'
                  }`}
                >
                  {preset.name}
                </button>
              );
            })}
          </div>
        </div>
      )}

      {supportsAmbiences && (
        <div>
          <p className="mb-1.5 text-[11px] font-medium uppercase tracking-wider text-gray-400">
            Misturar com ambiente (até 2)
          </p>
          <div className="flex flex-wrap gap-1.5" role="group" aria-label="Misturar ambientes na playlist">
            <button
              type="button"
              aria-pressed={currentAmbiences.length === 0}
              onClick={() => handleToggleAmbience(null)}
              className={`min-h-[40px] rounded-xl border px-2.5 text-xs font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                currentAmbiences.length === 0
                  ? 'border-violet-400 bg-violet-600/25 text-violet-100'
                  : 'border-studio-border bg-studio-card text-gray-300 hover:border-violet-500/60'
              }`}
            >
              Nenhum
            </button>
            {AMBIENCE_PRESET_IDS.map((ambId) => {
              const chip = getAmbienceChipStatus(currentAmbiences, ambId);
              return (
                <button
                  key={ambId}
                  type="button"
                  disabled={chip.disabled}
                  aria-pressed={chip.active}
                  title={chip.reason ?? undefined}
                  onClick={() => handleToggleAmbience(ambId)}
                  className={`min-h-[40px] rounded-xl border px-2.5 text-xs font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:cursor-not-allowed disabled:opacity-40 ${
                    chip.active
                      ? 'border-violet-400 bg-violet-600/25 text-violet-100'
                      : 'border-studio-border bg-studio-card text-gray-300 hover:border-violet-500/60'
                  }`}
                >
                  {getPresetById(ambId).shortLabel}
                </button>
              );
            })}
          </div>
        </div>
      )}
    </div>
  );
}
