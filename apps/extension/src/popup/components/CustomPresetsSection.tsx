import { useEffect, useMemo, useState, type FormEvent } from 'react';
import {
  CUSTOM_PRESET_FAMILIES,
  inferCustomPresetFamily,
  resolveCustomPresetFamily,
  type AudioSettings,
  type CustomPreset,
  type CustomPresetFamily,
  type ReverbRoomType,
} from '@slowcore/audio-presets';
import { Check, Pencil, Plus, Star, Trash2 } from 'lucide-react';
import type { TabMediaStatus } from '../../shared/messages';

interface CustomPresetsSectionProps {
  readonly tabStatus?: TabMediaStatus | null;
  readonly showRememberButton?: boolean;
  readonly customPresets: readonly CustomPreset[];
  readonly currentSettings: AudioSettings;
  readonly activeCustomPresetId?: string | null;
  readonly editingPreset?: CustomPreset | null;
  readonly onToggleRemember?: () => void;
  readonly onSaveCustomPreset: (
    name: string,
    family: CustomPresetFamily,
    existingId?: string,
  ) => Promise<boolean>;
  readonly onApplyCustomPreset: (preset: CustomPreset) => void;
  readonly onStartEditCustomPreset?: (preset: CustomPreset) => void;
  readonly onCancelEditCustomPreset?: () => void;
  readonly onDeleteCustomPreset: (id: string) => void;
}

type SavedFamilyFilter = 'all' | CustomPresetFamily;

const ROOM_SHORT_LABELS: Record<ReverbRoomType, string> = {
  none: 'Sem eco',
  room: 'Quarto',
  hall: 'Salão',
  cathedral: 'Catedral',
  dream: 'Etéreo',
};

const FAMILY_LABELS: Record<CustomPresetFamily, string> = {
  slowed: 'Slowed',
  nightcore: 'Acelerados',
  atmospheric: 'Ambiente',
};

const FAMILY_BADGE_STYLES: Record<CustomPresetFamily, string> = {
  slowed: 'border-violet-500/40 bg-violet-500/15 text-violet-200',
  nightcore: 'border-cyan-400/40 bg-cyan-500/15 text-cyan-200',
  atmospheric: 'border-indigo-400/40 bg-indigo-500/15 text-indigo-200',
};

const FAMILY_ACTIVE_CARD_STYLES: Record<CustomPresetFamily, string> = {
  slowed: 'border-violet-500 bg-violet-500/15 ring-1 ring-violet-500/40',
  nightcore: 'border-cyan-400 bg-cyan-500/15 ring-1 ring-cyan-400/40',
  atmospheric: 'border-indigo-400 bg-indigo-500/15 ring-1 ring-indigo-400/40',
};

const FAMILY_ACTIVE_PILL_STYLES: Record<CustomPresetFamily, string> = {
  slowed: 'bg-violet-500/25 text-violet-100',
  nightcore: 'bg-cyan-500/25 text-cyan-100',
  atmospheric: 'bg-indigo-500/25 text-indigo-100',
};

export function CustomPresetsSection({
  tabStatus = null,
  showRememberButton = true,
  customPresets,
  currentSettings,
  activeCustomPresetId = null,
  editingPreset = null,
  onToggleRemember,
  onSaveCustomPreset,
  onApplyCustomPreset,
  onStartEditCustomPreset,
  onCancelEditCustomPreset,
  onDeleteCustomPreset,
}: CustomPresetsSectionProps) {
  const [formOpen, setFormOpen] = useState(false);
  const [presetName, setPresetName] = useState('');
  const [presetFamily, setPresetFamily] = useState<CustomPresetFamily>(() =>
    inferCustomPresetFamily(currentSettings),
  );
  const [familyFilter, setFamilyFilter] = useState<SavedFamilyFilter>('all');
  const [formError, setFormError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const canRemember = Boolean(tabStatus?.supported && tabStatus.videoKey);

  useEffect(() => {
    if (editingPreset) {
      setFormOpen(true);
      setPresetName(editingPreset.name);
      setPresetFamily(resolveCustomPresetFamily(editingPreset));
      setFormError(null);
    }
  }, [editingPreset]);

  const countsByFamily = useMemo(() => {
    const counts: Record<SavedFamilyFilter, number> = {
      all: customPresets.length,
      slowed: 0,
      nightcore: 0,
      atmospheric: 0,
    };
    for (const preset of customPresets) {
      const fam = resolveCustomPresetFamily(preset);
      counts[fam] += 1;
    }
    return counts;
  }, [customPresets]);

  const visibleCustomPresets = useMemo(() => {
    if (familyFilter === 'all') {
      return customPresets;
    }
    return customPresets.filter(
      (preset) => resolveCustomPresetFamily(preset) === familyFilter,
    );
  }, [customPresets, familyFilter]);

  function openNewPresetForm(): void {
    if (editingPreset) {
      onCancelEditCustomPreset?.();
    }
    setPresetName('');
    setPresetFamily(inferCustomPresetFamily(currentSettings));
    setFormError(null);
    setFormOpen((prev) => (editingPreset ? true : !prev));
  }

  function closeForm(): void {
    setFormOpen(false);
    setFormError(null);
    if (editingPreset) {
      onCancelEditCustomPreset?.();
    }
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const trimmed = presetName.trim();
    if (trimmed.length === 0) {
      setFormError('Digite um nome para salvar seu preset.');
      return;
    }
    if (trimmed.length > 60) {
      setFormError('Use no máximo 60 caracteres para o nome.');
      return;
    }

    setSaving(true);
    setFormError(null);
    const saved = await onSaveCustomPreset(trimmed, presetFamily, editingPreset?.id);
    setSaving(false);

    if (saved) {
      setPresetName('');
      setFormOpen(false);
    } else {
      setFormError('Não foi possível salvar o preset agora.');
    }
  }

  return (
    <section className="space-y-2.5">
      <div className={showRememberButton ? 'grid grid-cols-2 gap-2' : 'flex justify-end'}>
        {showRememberButton && (
          <button
            type="button"
            onClick={onToggleRemember}
            disabled={!canRemember}
            aria-pressed={Boolean(tabStatus?.rememberedForVideo)}
            title={
              canRemember
                ? 'Salvar ou remover o preset específico desta música'
                : 'Abra um vídeo ou faixa no YouTube para lembrar por música'
            }
            className={`inline-flex items-center justify-center gap-1.5 rounded-xl border px-2.5 py-2 text-xs font-medium transition focus:outline-none focus:ring-2 focus:ring-violet-500 disabled:cursor-not-allowed disabled:opacity-45 ${
              tabStatus?.rememberedForVideo
                ? 'border-amber-400/60 bg-amber-500/15 text-amber-100'
                : 'border-studio-border bg-studio-card text-gray-200 hover:border-gray-600'
            }`}
          >
            <Star
              className={`h-3.5 w-3.5 shrink-0 ${
                tabStatus?.rememberedForVideo ? 'fill-amber-400 text-amber-400' : ''
              }`}
              aria-hidden="true"
            />
            <span className="truncate">
              {tabStatus?.rememberedForVideo
                ? 'Lembrado nesta música'
                : 'Lembrar nesta música'}
            </span>
          </button>
        )}

        <button
          type="button"
          onClick={openNewPresetForm}
          aria-expanded={formOpen}
          className="inline-flex items-center justify-center gap-1.5 rounded-xl border border-studio-border bg-studio-card px-2.5 py-2 text-xs font-medium text-gray-200 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus:ring-2 focus:ring-violet-500"
        >
          <Plus className="h-3.5 w-3.5 text-violet-300" aria-hidden="true" />
          <span>+ Salvar preset</span>
        </button>
      </div>

      {formOpen && (
        <form
          onSubmit={(e) => void handleSubmit(e)}
          className="space-y-2.5 rounded-xl border border-violet-500/40 bg-studio-card p-3"
        >
          <div>
            <label
              htmlFor="custom-preset-name"
              className="block text-xs font-medium text-gray-200"
            >
              {editingPreset
                ? `Editando preset "${editingPreset.name}" (${currentSettings.speed.toFixed(2)}x · ${ROOM_SHORT_LABELS[currentSettings.reverbRoom]})`
                : `Nome do novo preset (${currentSettings.speed.toFixed(2)}x · ${ROOM_SHORT_LABELS[currentSettings.reverbRoom]})`}
            </label>
            {editingPreset && (
              <p className="mt-0.5 text-[11px] text-violet-200/80">
                Ajuste os controles em Ajuste fino (Manual) e clique em Salvar alterações.
              </p>
            )}
          </div>

          <div className="grid grid-cols-1 gap-2 sm:grid-cols-[minmax(0,1fr),128px]">
            <input
              id="custom-preset-name"
              type="text"
              maxLength={60}
              value={presetName}
              onChange={(e) => {
                setPresetName(e.target.value);
                if (formError) setFormError(null);
              }}
              placeholder="Ex: Super Slowed 0.68x"
              className="min-w-0 flex-1 rounded-lg border border-studio-border bg-studio-bg px-2.5 py-1.5 text-xs text-gray-100 placeholder:text-gray-500 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
            />

            <div>
              <label htmlFor="custom-preset-family" className="sr-only">
                Categoria do preset personalizado
              </label>
              <select
                id="custom-preset-family"
                aria-label="Categoria do preset personalizado"
                value={presetFamily}
                onChange={(e) => setPresetFamily(e.target.value as CustomPresetFamily)}
                className="w-full rounded-lg border border-studio-border bg-studio-bg px-2 py-1.5 text-xs text-gray-100 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
              >
                {CUSTOM_PRESET_FAMILIES.map((family) => (
                  <option key={family} value={family}>
                    {FAMILY_LABELS[family]}
                  </option>
                ))}
              </select>
            </div>
          </div>

          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={closeForm}
              className="rounded-lg border border-studio-border bg-studio-bg px-2.5 py-1.5 text-xs text-gray-300 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500"
            >
              Cancelar
            </button>
            <button
              type="submit"
              disabled={saving}
              className="inline-flex items-center gap-1 rounded-lg bg-violet-600 px-3 py-1.5 text-xs font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-50"
            >
              <Check className="h-3.5 w-3.5" aria-hidden="true" />
              <span>{editingPreset ? 'Salvar alterações' : 'Salvar'}</span>
            </button>
          </div>

          {formError && (
            <p role="alert" className="text-[11px] text-rose-300">
              {formError}
            </p>
          )}
        </form>
      )}

      {customPresets.length > 0 && (
        <div className="space-y-2">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3 className="text-[11px] font-semibold uppercase tracking-wider text-gray-400">
              Seus presets salvos
            </h3>
            <span className="text-[11px] text-gray-500">
              {visibleCustomPresets.length} de {customPresets.length}
            </span>
          </div>

          <div
            role="group"
            aria-label="Filtrar presets salvos por categoria"
            className="flex flex-wrap gap-1.5"
          >
            {(
              [
                { id: 'all', label: 'Todas' },
                { id: 'slowed', label: 'Slowed' },
                { id: 'nightcore', label: 'Acelerados' },
                { id: 'atmospheric', label: 'Ambiente' },
              ] as const
            ).map((tab) => {
              const selected = familyFilter === tab.id;
              return (
                <button
                  key={tab.id}
                  type="button"
                  aria-label={`Filtrar salvos: ${tab.label}`}
                  aria-pressed={selected}
                  onClick={() => setFamilyFilter(tab.id)}
                  className={`rounded-lg border px-2 py-0.5 text-[10px] font-medium transition focus:outline-none focus:ring-2 focus:ring-violet-500 ${
                    selected
                      ? 'border-violet-500/70 bg-violet-500/20 text-violet-100'
                      : 'border-studio-border bg-studio-bg text-gray-400 hover:border-gray-600 hover:text-gray-200'
                  }`}
                >
                  {tab.label} ({countsByFamily[tab.id]})
                </button>
              );
            })}
          </div>

          {visibleCustomPresets.length === 0 ? (
            <p className="rounded-xl border border-studio-border bg-studio-card/60 px-3 py-2 text-[11px] text-gray-400">
              Nenhum preset salvo nesta categoria ainda.
            </p>
          ) : (
            <div className="space-y-1.5">
              {visibleCustomPresets.map((preset) => {
                const family = resolveCustomPresetFamily(preset);
                const isActive =
                  currentSettings.enabled &&
                  currentSettings.presetId === 'custom' &&
                  activeCustomPresetId === preset.id;
                const isEditing = editingPreset?.id === preset.id;

                return (
                  <div
                    key={preset.id}
                    className={`flex items-center justify-between gap-2 rounded-xl border px-3 py-2 transition ${
                      isActive
                        ? FAMILY_ACTIVE_CARD_STYLES[family]
                        : 'border-studio-border bg-studio-card hover:border-gray-600'
                    }`}
                  >
                    <button
                      type="button"
                      aria-pressed={isActive}
                      onClick={() => onApplyCustomPreset(preset)}
                      className="min-w-0 flex-1 rounded-lg text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500"
                    >
                      <div className="flex flex-wrap items-center gap-1.5">
                        <span className="truncate text-xs font-semibold text-gray-100 hover:text-violet-200">
                          {preset.name}
                        </span>
                        <span
                          className={`rounded border px-1.5 py-0.5 text-[10px] font-medium ${FAMILY_BADGE_STYLES[family]}`}
                        >
                          {FAMILY_LABELS[family]}
                        </span>
                        {isActive && (
                          <span
                            className={`rounded px-1.5 py-0.5 text-[10px] font-semibold ${FAMILY_ACTIVE_PILL_STYLES[family]}`}
                          >
                            Ativo
                          </span>
                        )}
                        {isEditing && (
                          <span className="rounded border border-amber-400/40 bg-amber-500/15 px-1.5 py-0.5 text-[10px] font-semibold text-amber-200">
                            Editando
                          </span>
                        )}
                      </div>
                      <div className="mt-0.5 text-[11px] text-gray-400">
                        {preset.settings.speed.toFixed(2)}x ·{' '}
                        {ROOM_SHORT_LABELS[preset.settings.reverbRoom]} (
                        {Math.round(preset.settings.reverbWet * 100)}%)
                      </div>
                    </button>

                    <div className="flex shrink-0 items-center gap-1">
                      {onStartEditCustomPreset && (
                        <button
                          type="button"
                          onClick={() => onStartEditCustomPreset(preset)}
                          aria-label={`Alterar preset ${preset.name}`}
                          title="Abrir nos controles manuais para alterar"
                          className="inline-flex items-center gap-1 rounded-lg border border-studio-border bg-studio-bg px-2 py-1 text-[11px] font-medium text-gray-200 transition hover:border-violet-400 hover:text-white focus:outline-none focus:ring-2 focus:ring-violet-500"
                        >
                          <Pencil className="h-3 w-3" aria-hidden="true" />
                          <span>Alterar</span>
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => onDeleteCustomPreset(preset.id)}
                        aria-label={`Excluir preset ${preset.name}`}
                        className="rounded-lg p-1.5 text-gray-400 transition hover:bg-rose-500/15 hover:text-rose-300 focus:outline-none focus:ring-2 focus:ring-rose-500"
                      >
                        <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                      </button>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}
    </section>
  );
}
