import {
  OFFICIAL_PRESETS,
  type AudioPresetDefinition,
  type AudioSettings,
  type OfficialPresetId,
  type PresetFamily,
  type ReverbRoomType,
} from '@slowcore/audio-presets';

interface PresetGridProps {
  readonly activeSettings: AudioSettings;
  readonly onSelectPreset: (presetId: OfficialPresetId) => void;
  readonly disabled?: boolean;
}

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
  if (preset.id === 'normal') {
    return 'Som original';
  }
  if (preset.id === '8d-audio') {
    return '1.00x · Movimento 8D';
  }
  return `${preset.settings.speed.toFixed(2)}x · ${ROOM_SHORT_LABELS[preset.settings.reverbRoom]}`;
}

export function PresetGrid({
  activeSettings,
  onSelectPreset,
  disabled = false,
}: PresetGridProps) {
  return (
    <section aria-labelledby="presets-heading">
      <div className="mb-2 flex items-center justify-between">
        <h2
          id="presets-heading"
          className="text-[11px] font-semibold uppercase tracking-wider text-gray-400"
        >
          Presets rápidos (1 clique)
        </h2>
        {activeSettings.enabled && activeSettings.presetId === 'custom' && (
          <span className="rounded-full border border-fuchsia-500/40 bg-fuchsia-500/15 px-2 py-0.5 text-[10px] font-medium text-fuchsia-200">
            Ajuste personalizado
          </span>
        )}
      </div>

      <div className="grid grid-cols-2 gap-2">
        {OFFICIAL_PRESETS.map((preset) => {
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
              className={`group flex flex-col items-start rounded-xl border px-3 py-2 text-left transition focus:outline-none focus:ring-2 focus:ring-violet-500 disabled:opacity-50 ${
                isActive
                  ? ACTIVE_FAMILY_STYLES[preset.family]
                  : 'border-studio-border bg-studio-card text-gray-200 hover:border-gray-600 hover:bg-[#1C212E]'
              }`}
            >
              <div className="flex w-full items-center justify-between gap-1.5">
                <span className="truncate text-xs font-semibold">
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
      </div>
    </section>
  );
}
