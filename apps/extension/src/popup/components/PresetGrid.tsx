import { useState } from 'react';
import {
  AMBIENCE_PRESET_IDS,
  OFFICIAL_PRESETS,
  getPresetById,
  type AmbiencePresetId,
  type AudioPresetDefinition,
  type AudioSettings,
  type OfficialPresetId,
  type PresetFamily,
  type ReverbRoomType,
} from '@slowcore/audio-presets';
import {
  canMixAmbiences,
  currentAmbiences,
  getAmbienceChipState,
  mixLabelForCurrent,
} from '../../shared/presetSelection';

interface PresetGridProps {
  readonly activeSettings: AudioSettings;
  readonly onSelectPreset: (presetId: OfficialPresetId) => void;
  readonly onSelectCustom?: () => void;
  /**
   * Fases 6 e 7: liga/desliga um ambiente na mistura do preset de velocidade ativo (até 2;
   * `null` = Nenhum).
   */
  readonly onSelectAmbience?: (ambienceId: AmbiencePresetId | null) => void;
  readonly isCustomPresetActive?: boolean;
  readonly activeCustomPresetName?: string | null;
  /** Etapa 7.7: personalizado salvo de Slowed/Nightcore ativo (base da mistura). */
  readonly customMixBase?: AudioSettings | null;
  readonly disabled?: boolean;
  readonly columnsClassName?: string;
}

type CategoryFilter = 'all' | 'slowed' | 'nightcore' | 'atmospheric';

const CATEGORY_TABS: readonly { readonly id: CategoryFilter; readonly label: string }[] = [
  { id: 'all', label: 'Todos' },
  { id: 'slowed', label: 'Slowed' },
  { id: 'nightcore', label: 'Acelerados' },
  { id: 'atmospheric', label: 'Ambiente' },
];

const ROOM_SHORT_LABELS: Record<ReverbRoomType, string> = {
  none: 'Sem eco',
  room: 'Quarto',
  hall: 'Salão',
  cathedral: 'Catedral',
  dream: 'Etéreo',
};

const ACTIVE_FAMILY_STYLES: Record<PresetFamily, string> = {
  neutral: 'border-slate-400 bg-slate-500/15 text-slate-100 ring-1 ring-slate-400/30',
  slowed: 'border-violet-500 bg-violet-500/15 text-violet-50 ring-1 ring-violet-500/40',
  nightcore: 'border-cyan-400 bg-cyan-500/15 text-cyan-50 ring-1 ring-cyan-400/40',
  atmospheric:
    'border-indigo-400 bg-indigo-500/15 text-indigo-50 ring-1 ring-indigo-400/40',
};

const BADGE_FAMILY_STYLES: Record<PresetFamily, string> = {
  neutral: 'bg-slate-400/20 text-slate-200',
  slowed: 'bg-violet-500/25 text-violet-200',
  nightcore: 'bg-cyan-500/25 text-cyan-200',
  atmospheric: 'bg-indigo-500/25 text-indigo-200',
};

function formatPresetSummary(preset: AudioPresetDefinition): string {
  switch (preset.id) {
    case 'normal':
      return 'Som original';
    case '8d-audio':
      return '1.00x · Movimento 8D';
    case 'daycore':
      return '0.81x · Seco/Grave';
    case 'sped-up':
      return '1.15x · Limpo';
    case 'lofi':
      return '0.95x · Vinil quente';
    case 'muffled':
      return 'Abafado 950 Hz';
    case 'underwater':
      return 'Fundo + Eco';
    case 'vintage-radio':
      return 'AM 380–3k Hz';
    case 'bass-boost':
      return '1.00x · +7 dB';
    case 'empty-mall':
      return 'Catedral · Vaporwave';
    case 'concert-hall':
      return 'Salão · Arena';
    case 'phonk-drive':
      return '+6.5 dB · Saturado';
    case 'cassette':
      return 'Fita K7 · Chiado';
    case 'rain':
      return 'Chuva · Quarto';
    case 'storm':
      return 'Tempestade · Trovões';
    default:
      return `${preset.settings.speed.toFixed(2)}x · ${ROOM_SHORT_LABELS[preset.settings.reverbRoom]}`;
  }
}

export function PresetGrid({
  activeSettings,
  onSelectPreset,
  onSelectCustom,
  onSelectAmbience,
  isCustomPresetActive = false,
  activeCustomPresetName = null,
  customMixBase = null,
  disabled = false,
  columnsClassName = 'grid-cols-2',
}: PresetGridProps) {
  const [category, setCategory] = useState<CategoryFilter>('all');

  const isFreeCustomActive =
    activeSettings.enabled &&
    activeSettings.presetId === 'custom' &&
    !isCustomPresetActive;
  const showCustomCard =
    Boolean(onSelectCustom) && (category === 'all' || isFreeCustomActive);

  // Etapa 7.7: também com um personalizado salvo de Slowed/Nightcore (customMixBase)
  const mixedAmbiences = currentAmbiences(activeSettings, customMixBase);
  const showMixRow =
    Boolean(onSelectAmbience) && canMixAmbiences(activeSettings, customMixBase);
  const mixedLabel =
    mixLabelForCurrent(activeSettings, activeCustomPresetName, customMixBase) || null;

  const visiblePresets =
    category === 'all'
      ? OFFICIAL_PRESETS
      : OFFICIAL_PRESETS.filter(
          (preset) => preset.family === category || preset.id === 'normal',
        );

  return (
    <section aria-labelledby="presets-heading">
      <div className="mb-2 flex items-center justify-between gap-2">
        <h2
          id="presets-heading"
          className="text-[11px] font-semibold uppercase tracking-wider text-gray-400"
        >
          Presets rápidos (1 clique)
        </h2>
        {activeSettings.enabled && activeSettings.presetId === 'custom' && (
          <span className="max-w-[170px] truncate rounded-full border border-fuchsia-500/40 bg-fuchsia-500/15 px-2 py-0.5 text-[10px] font-medium text-fuchsia-200">
            {isCustomPresetActive && activeCustomPresetName
              ? `Salvo: ${activeCustomPresetName}`
              : 'Ajuste personalizado'}
          </span>
        )}
        {activeSettings.enabled && mixedLabel !== null && (
          <span
            data-testid="mixed-preset-badge"
            title={mixedLabel}
            className="max-w-[210px] truncate rounded-full border border-indigo-400/40 bg-indigo-500/15 px-2 py-0.5 text-[10px] font-medium text-indigo-100"
          >
            {mixedLabel}
          </span>
        )}
      </div>

      <div
        role="group"
        aria-label="Filtrar presets por estilo"
        className="mb-2.5 flex flex-wrap gap-1.5"
      >
        {CATEGORY_TABS.map((tab) => {
          const active = category === tab.id;
          return (
            <button
              key={tab.id}
              type="button"
              aria-pressed={active}
              onClick={() => setCategory(tab.id)}
              className={`rounded-lg border px-2.5 py-1 text-[11px] font-medium transition focus:outline-none focus:ring-2 focus:ring-violet-500 ${
                active
                  ? 'border-violet-500/70 bg-violet-500/20 text-violet-100'
                  : 'border-studio-border bg-studio-bg text-gray-400 hover:border-gray-600 hover:text-gray-200'
              }`}
            >
              {tab.label}
            </button>
          );
        })}
      </div>

      <div className={`grid gap-2 ${columnsClassName}`}>
        {visiblePresets.map((preset) => {
          const isActive =
            preset.id === 'normal'
              ? !activeSettings.enabled || activeSettings.presetId === 'normal'
              : activeSettings.enabled && activeSettings.presetId === preset.id;

          return (
            <button
              key={preset.id}
              type="button"
              disabled={disabled}
              aria-pressed={isActive}
              title={preset.description}
              onClick={() => onSelectPreset(preset.id as OfficialPresetId)}
              className={`group flex flex-col items-start rounded-xl border px-2.5 py-2 text-left transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:opacity-50 ${
                isActive
                  ? ACTIVE_FAMILY_STYLES[preset.family]
                  : 'border-studio-border bg-studio-card text-gray-200 hover:border-gray-600 hover:bg-[#1C212E]'
              }`}
            >
              <div className="flex w-full flex-wrap items-center justify-between gap-x-1.5 gap-y-0.5">
                <span className="text-xs font-semibold leading-tight">
                  {preset.shortLabel}
                </span>
                {isActive && (
                  <span
                    className={`shrink-0 rounded px-1.5 py-0.5 text-[10px] font-semibold ${
                      BADGE_FAMILY_STYLES[preset.family]
                    }`}
                  >
                    Ativo
                  </span>
                )}
              </div>
              <span className="mt-0.5 text-[11px] text-gray-400 group-hover:text-gray-300">
                {formatPresetSummary(preset)}
              </span>
            </button>
          );
        })}

        {showCustomCard && onSelectCustom && (
          <button
            type="button"
            disabled={disabled}
            aria-pressed={isFreeCustomActive}
            title="Ativar ajuste manual livre nos controles abaixo"
            onClick={onSelectCustom}
            className={`group flex flex-col items-start rounded-xl border px-2.5 py-2 text-left transition focus:outline-none focus-visible:ring-2 focus-visible:ring-fuchsia-500 disabled:opacity-50 ${
              isFreeCustomActive
                ? 'border-fuchsia-400 bg-fuchsia-500/15 text-fuchsia-50 ring-1 ring-fuchsia-400/40'
                : 'border-dashed border-studio-border bg-studio-card/80 text-gray-200 hover:border-fuchsia-400/60 hover:bg-[#1C212E]'
            }`}
          >
            <div className="flex w-full flex-wrap items-center justify-between gap-x-1.5 gap-y-0.5">
              <span className="text-xs font-semibold leading-tight">
                Personalizado
              </span>
              {isFreeCustomActive && (
                <span className="shrink-0 rounded bg-fuchsia-500/25 px-1.5 py-0.5 text-[10px] font-semibold text-fuchsia-200">
                  Ativo
                </span>
              )}
            </div>
            <span className="mt-0.5 text-[11px] text-gray-400 group-hover:text-gray-300">
              {isFreeCustomActive
                ? `${activeSettings.speed.toFixed(2)}x · ${ROOM_SHORT_LABELS[activeSettings.reverbRoom]}`
                : 'Ajuste manual livre'}
            </span>
          </button>
        )}
      </div>

      {showMixRow && onSelectAmbience && (
        <div
          role="group"
          aria-label="Misturar com ambiente"
          className="mt-2.5 rounded-xl border border-studio-border bg-studio-bg/60 p-2"
        >
          <p className="mb-1.5 text-[11px] font-semibold text-gray-300">
            Misturar com ambiente <span className="font-normal text-gray-500">(até 2)</span>:
          </p>
          <div className="flex flex-wrap gap-1.5">
            {([null, ...AMBIENCE_PRESET_IDS] as const).map((ambienceId) => {
              const chip =
                ambienceId === null
                  ? { active: mixedAmbiences.length === 0, disabled: false, reason: null }
                  : getAmbienceChipState(activeSettings, ambienceId, customMixBase);
              const active = chip.active;
              const label = ambienceId === null ? 'Nenhum' : getPresetById(ambienceId).shortLabel;
              return (
                <button
                  key={ambienceId ?? 'none'}
                  type="button"
                  disabled={disabled}
                  aria-pressed={active}
                  aria-disabled={chip.disabled || undefined}
                  title={
                    chip.reason ??
                    (ambienceId === null
                      ? customMixBase
                        ? 'Sem ambiente: volta ao seu personalizado'
                        : 'Sem ambiente: só a velocidade do preset'
                      : getPresetById(ambienceId).description)
                  }
                  onClick={() => {
                    if (!chip.disabled) onSelectAmbience(ambienceId);
                  }}
                  className={`rounded-lg border px-2 py-1 text-[11px] font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-indigo-400 disabled:opacity-50 ${
                    active
                      ? 'border-indigo-400 bg-indigo-500/20 text-indigo-50'
                      : chip.disabled
                        ? 'cursor-not-allowed border-studio-border bg-studio-card text-gray-500 opacity-40'
                        : 'border-studio-border bg-studio-card text-gray-300 hover:border-gray-600 hover:text-gray-100'
                  }`}
                >
                  {label}
                </button>
              );
            })}
          </div>
        </div>
      )}
    </section>
  );
}
