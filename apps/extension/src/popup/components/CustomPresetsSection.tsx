import { useState, type FormEvent } from 'react';
import type { AudioSettings, CustomPreset, ReverbRoomType } from '@slowcore/audio-presets';
import { Plus, Star, Trash2 } from 'lucide-react';
import type { TabMediaStatus } from '../../shared/messages';

interface CustomPresetsSectionProps {
  readonly tabStatus: TabMediaStatus;
  readonly customPresets: readonly CustomPreset[];
  readonly currentSettings: AudioSettings;
  readonly onToggleRemember: () => void;
  readonly onSaveCustomPreset: (name: string) => Promise<boolean>;
  readonly onApplyCustomPreset: (preset: CustomPreset) => void;
  readonly onDeleteCustomPreset: (id: string) => void;
}

const ROOM_SHORT_LABELS: Record<ReverbRoomType, string> = {
  none: 'Sem eco',
  room: 'Quarto',
  hall: 'Salão',
  cathedral: 'Catedral',
  dream: 'Etéreo',
};

export function CustomPresetsSection({
  tabStatus,
  customPresets,
  currentSettings,
  onToggleRemember,
  onSaveCustomPreset,
  onApplyCustomPreset,
  onDeleteCustomPreset,
}: CustomPresetsSectionProps) {
  const [formOpen, setFormOpen] = useState(false);
  const [presetName, setPresetName] = useState('');
  const [formError, setFormError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const canRemember = tabStatus.supported && Boolean(tabStatus.videoKey);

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
    const saved = await onSaveCustomPreset(trimmed);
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
      <div className="grid grid-cols-2 gap-2">
        <button
          type="button"
          onClick={onToggleRemember}
          disabled={!canRemember}
          aria-pressed={tabStatus.rememberedForVideo}
          title={
            canRemember
              ? 'Salvar ou remover o preset específico desta música'
              : 'Abra um vídeo ou faixa no YouTube para lembrar por música'
          }
          className={`inline-flex items-center justify-center gap-1.5 rounded-xl border px-2.5 py-2 text-xs font-medium transition focus:outline-none focus:ring-2 focus:ring-violet-500 disabled:cursor-not-allowed disabled:opacity-45 ${
            tabStatus.rememberedForVideo
              ? 'border-amber-400/60 bg-amber-500/15 text-amber-100'
              : 'border-studio-border bg-studio-card text-gray-200 hover:border-gray-600'
          }`}
        >
          <Star
            className={`h-3.5 w-3.5 shrink-0 ${
              tabStatus.rememberedForVideo ? 'fill-amber-400 text-amber-400' : ''
            }`}
            aria-hidden="true"
          />
          <span className="truncate">
            {tabStatus.rememberedForVideo
              ? 'Lembrado nesta música'
              : 'Lembrar nesta música'}
          </span>
        </button>

        <button
          type="button"
          onClick={() => {
            setFormOpen((prev) => !prev);
            setFormError(null);
          }}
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
          className="rounded-xl border border-violet-500/40 bg-studio-card p-3"
        >
          <label
            htmlFor="custom-preset-name"
            className="block text-xs font-medium text-gray-200"
          >
            Nome do novo preset ({currentSettings.speed.toFixed(2)}x ·{' '}
            {ROOM_SHORT_LABELS[currentSettings.reverbRoom]})
          </label>
          <div className="mt-2 flex gap-2">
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
            <button
              type="submit"
              disabled={saving}
              className="rounded-lg bg-violet-600 px-3 py-1.5 text-xs font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-50"
            >
              Salvar
            </button>
            <button
              type="button"
              onClick={() => {
                setFormOpen(false);
                setFormError(null);
              }}
              className="rounded-lg border border-studio-border bg-studio-bg px-2.5 py-1.5 text-xs text-gray-300 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500"
            >
              Cancelar
            </button>
          </div>
          {formError && (
            <p role="alert" className="mt-1.5 text-[11px] text-rose-300">
              {formError}
            </p>
          )}
        </form>
      )}

      {customPresets.length > 0 && (
        <div className="space-y-1.5">
          <h3 className="text-[11px] font-semibold uppercase tracking-wider text-gray-400">
            Seus presets salvos
          </h3>
          <div className="space-y-1.5">
            {customPresets.map((preset) => (
              <div
                key={preset.id}
                className="flex items-center justify-between gap-2 rounded-xl border border-studio-border bg-studio-card px-3 py-2"
              >
                <button
                  type="button"
                  onClick={() => onApplyCustomPreset(preset)}
                  className="min-w-0 flex-1 rounded-lg text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500"
                >
                  <div className="truncate text-xs font-semibold text-gray-100 hover:text-violet-200">
                    {preset.name}
                  </div>
                  <div className="text-[11px] text-gray-400">
                    {preset.settings.speed.toFixed(2)}x ·{' '}
                    {ROOM_SHORT_LABELS[preset.settings.reverbRoom]} (
                    {Math.round(preset.settings.reverbWet * 100)}%)
                  </div>
                </button>
                <button
                  type="button"
                  onClick={() => onDeleteCustomPreset(preset.id)}
                  aria-label={`Excluir preset ${preset.name}`}
                  className="rounded-lg p-1.5 text-gray-400 transition hover:bg-rose-500/15 hover:text-rose-300 focus:outline-none focus:ring-2 focus:ring-rose-500"
                >
                  <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                </button>
              </div>
            ))}
          </div>
        </div>
      )}
    </section>
  );
}
