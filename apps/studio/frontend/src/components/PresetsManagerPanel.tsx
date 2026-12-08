import {
  CUSTOM_PRESET_FAMILIES,
  inferCustomPresetFamily,
  parsePresetJson,
  resolveCustomPresetFamily,
  type AudioSettings,
  type CustomPreset,
  type CustomPresetFamily,
  type PresetExportEnvelope,
} from '@slowcore/audio-presets';
import { Check, Download, Pencil, Plus, Trash2, Upload } from 'lucide-react';
import { useEffect, useMemo, useRef, useState } from 'react';
import type { PresetImportResponse } from '../types/studio.js';
import {
  CUSTOM_FAMILY_BADGE_STYLES,
  CUSTOM_FAMILY_LABELS,
} from '../utils/formatters.js';

interface PresetsManagerPanelProps {
  currentSettings: AudioSettings;
  customPresets: CustomPreset[];
  activeCustomPresetId?: string | null;
  onSaveCurrentPreset: (name: string, family: CustomPresetFamily) => Promise<void>;
  onApplyCustomPreset: (preset: CustomPreset) => void;
  onStartEditCustomPreset?: (preset: CustomPreset) => void;
  onDeleteCustomPreset: (presetId: string) => Promise<void>;
  onImportEnvelope: (envelope: PresetExportEnvelope) => Promise<PresetImportResponse>;
  onExportEnvelope: () => Promise<PresetExportEnvelope>;
}

type SavedFamilyFilter = 'all' | CustomPresetFamily;

export function PresetsManagerPanel({
  currentSettings,
  customPresets,
  activeCustomPresetId = null,
  onSaveCurrentPreset,
  onApplyCustomPreset,
  onStartEditCustomPreset,
  onDeleteCustomPreset,
  onImportEnvelope,
  onExportEnvelope,
}: PresetsManagerPanelProps) {
  const jsonInputRef = useRef<HTMLInputElement | null>(null);
  const [newName, setNewName] = useState('');
  const [newFamily, setNewFamily] = useState<CustomPresetFamily>(() =>
    inferCustomPresetFamily(currentSettings),
  );
  const [familyTouched, setFamilyTouched] = useState(false);
  const [familyFilter, setFamilyFilter] = useState<SavedFamilyFilter>('all');
  const [pastedJson, setPastedJson] = useState('');
  const [saving, setSaving] = useState(false);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [localError, setLocalError] = useState<string | null>(null);

  useEffect(() => {
    if (!familyTouched) {
      setNewFamily(inferCustomPresetFamily(currentSettings));
    }
  }, [currentSettings, familyTouched]);

  const countsByFamily = useMemo(() => {
    const counts: Record<SavedFamilyFilter, number> = {
      all: customPresets.length,
      slowed: 0,
      nightcore: 0,
      atmospheric: 0,
    };
    for (const preset of customPresets) {
      counts[resolveCustomPresetFamily(preset)] += 1;
    }
    return counts;
  }, [customPresets]);

  const visiblePresets = useMemo(() => {
    if (familyFilter === 'all') {
      return customPresets;
    }
    return customPresets.filter(
      (preset) => resolveCustomPresetFamily(preset) === familyFilter,
    );
  }, [customPresets, familyFilter]);

  async function handleSave(e: React.FormEvent) {
    e.preventDefault();
    if (!newName.trim()) return;
    setSaving(true);
    setLocalError(null);
    setFeedback(null);
    try {
      await onSaveCurrentPreset(newName.trim(), newFamily);
      setFeedback(`Preset "${newName.trim()}" salvo no estúdio.`);
      setNewName('');
      setFamilyTouched(false);
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : 'Erro ao salvar preset.');
    } finally {
      setSaving(false);
    }
  }

  async function handleImportRaw(rawJson: string) {
    setLocalError(null);
    setFeedback(null);
    try {
      const envelope = parsePresetJson(rawJson);
      const summary = await onImportEnvelope(envelope);
      setFeedback(
        `Importação concluída: ${summary.importedCount} preset(s) processado(s) (${summary.createdCount} novo(s), ${summary.updatedCount} atualizado(s)).`,
      );
      setPastedJson('');
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : 'Falha ao importar JSON de presets.');
    }
  }

  async function handleExport() {
    setLocalError(null);
    setFeedback(null);
    try {
      const envelope = await onExportEnvelope();
      const blob = new Blob([JSON.stringify(envelope, null, 2)], {
        type: 'application/json',
      });
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = 'slowcore-presets.json';
      document.body.appendChild(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(url);
      setFeedback(`Exportado slowcore-presets.json com ${envelope.presets.length} preset(s).`);
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : 'Erro ao exportar JSON.');
    }
  }

  return (
    <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
      {/* Salvar e gerenciar presets no SQLite */}
      <section className="rounded-xl border border-studio-border bg-studio-card p-4 sm:p-5">
        <h2 className="text-lg font-bold text-white">Presets Personalizados</h2>
        <p className="mt-1 text-xs text-slate-400">
          Salve seus ajustes favoritos por categoria para reutilizar no Estúdio Web e na Extensão.
        </p>

        <form
          onSubmit={(e) => void handleSave(e)}
          className="mt-4 grid grid-cols-1 gap-2 sm:grid-cols-[minmax(0,1fr),140px,auto]"
        >
          <div>
            <label htmlFor="custom-preset-name" className="sr-only">
              Nome do preset personalizado
            </label>
            <input
              id="custom-preset-name"
              type="text"
              maxLength={60}
              placeholder="Nome do preset (ex.: Slowed Madrugada)"
              value={newName}
              onChange={(e) => setNewName(e.target.value)}
              className="w-full min-w-0 rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white placeholder:text-slate-500"
            />
          </div>

          <div>
            <label htmlFor="custom-preset-family-select" className="sr-only">
              Categoria do preset personalizado
            </label>
            <select
              id="custom-preset-family-select"
              aria-label="Categoria do preset personalizado"
              value={newFamily}
              onChange={(e) => {
                setFamilyTouched(true);
                setNewFamily(e.target.value as CustomPresetFamily);
              }}
              className="w-full rounded-lg border border-studio-border bg-studio-bg px-2.5 py-2 text-sm text-white"
            >
              {CUSTOM_PRESET_FAMILIES.map((family) => (
                <option key={family} value={family}>
                  {CUSTOM_FAMILY_LABELS[family]}
                </option>
              ))}
            </select>
          </div>

          <button
            type="submit"
            disabled={saving || !newName.trim()}
            className="inline-flex items-center justify-center gap-1.5 rounded-lg bg-violet-600 px-3.5 py-2 text-sm font-semibold text-white hover:bg-violet-500 disabled:opacity-40"
          >
            <Plus className="h-4 w-4" aria-hidden="true" />
            <span>Salvar ajuste atual</span>
          </button>
        </form>

        <p className="mt-2 text-[11px] text-slate-400">
          Ajuste atual: {currentSettings.speed.toFixed(2)}x · Eco{' '}
          {Math.round(currentSettings.reverbWet * 100)}% ({currentSettings.reverbRoom})
        </p>

        {customPresets.length > 0 && (
          <div
            role="group"
            aria-label="Filtrar presets salvos por categoria"
            className="mt-3 flex flex-wrap gap-1.5"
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
                  className={`rounded-full border px-2.5 py-1 text-xs font-medium transition ${
                    selected
                      ? 'border-violet-400 bg-violet-500/20 text-white'
                      : 'border-studio-border bg-studio-bg text-slate-300 hover:text-white'
                  }`}
                >
                  {tab.label} ({countsByFamily[tab.id]})
                </button>
              );
            })}
          </div>
        )}

        <div className="mt-4 space-y-2">
          {customPresets.length === 0 ? (
            <div className="rounded-lg border border-studio-border bg-studio-bg/60 p-4 text-xs text-slate-400">
              Nenhum preset personalizado salvo ainda.
            </div>
          ) : visiblePresets.length === 0 ? (
            <div className="rounded-lg border border-studio-border bg-studio-bg/60 p-4 text-xs text-slate-400">
              Nenhum preset personalizado nesta categoria ainda.
            </div>
          ) : (
            visiblePresets.map((preset) => {
              const family = resolveCustomPresetFamily(preset);
              const isActive =
                currentSettings.enabled &&
                currentSettings.presetId === 'custom' &&
                activeCustomPresetId === preset.id;

              return (
                <div
                  key={preset.id}
                  className={`flex flex-wrap items-center justify-between gap-2 rounded-lg border p-3 transition ${
                    isActive
                      ? 'border-violet-400/80 bg-violet-500/15'
                      : 'border-studio-border bg-studio-bg/80'
                  }`}
                >
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <p className="truncate text-sm font-semibold text-white">{preset.name}</p>
                      <span
                        className={`rounded-full border px-2 py-0.5 text-[10px] font-medium ${CUSTOM_FAMILY_BADGE_STYLES[family]}`}
                      >
                        {CUSTOM_FAMILY_LABELS[family]}
                      </span>
                      {isActive && (
                        <span className="rounded-full border border-violet-400/40 bg-violet-500/25 px-2 py-0.5 text-[10px] font-semibold text-violet-100">
                          Ativo
                        </span>
                      )}
                    </div>
                    <p className="mt-0.5 text-xs text-slate-400">
                      {preset.settings.speed.toFixed(2)}x · Eco{' '}
                      {Math.round(preset.settings.reverbWet * 100)}% · Graves{' '}
                      {preset.settings.bassBoostDb > 0 ? '+' : ''}
                      {preset.settings.bassBoostDb.toFixed(1)} dB
                    </p>
                  </div>

                  <div className="flex items-center gap-1.5">
                    {onStartEditCustomPreset && (
                      <button
                        type="button"
                        aria-label={`Alterar preset ${preset.name}`}
                        onClick={() => onStartEditCustomPreset(preset)}
                        className="inline-flex items-center gap-1 rounded-lg border border-studio-border bg-studio-card px-2.5 py-1 text-xs font-medium text-slate-200 hover:border-violet-400 hover:text-white"
                      >
                        <Pencil className="h-3.5 w-3.5" aria-hidden="true" />
                        <span>Alterar</span>
                      </button>
                    )}
                    <button
                      type="button"
                      aria-pressed={isActive}
                      onClick={() => onApplyCustomPreset(preset)}
                      className="inline-flex items-center gap-1 rounded-lg border border-violet-400/50 bg-violet-500/15 px-2.5 py-1 text-xs font-semibold text-violet-200 hover:bg-violet-500/25"
                    >
                      <Check className="h-3.5 w-3.5" aria-hidden="true" />
                      <span>{isActive ? 'Ativo' : 'Aplicar'}</span>
                    </button>
                    <button
                      type="button"
                      aria-label={`Excluir preset ${preset.name}`}
                      onClick={() => void onDeleteCustomPreset(preset.id)}
                      className="rounded-lg p-1.5 text-slate-400 hover:bg-rose-500/15 hover:text-rose-300"
                    >
                      <Trash2 className="h-4 w-4" aria-hidden="true" />
                    </button>
                  </div>
                </div>
              );
            })
          )}
        </div>
      </section>

      {/* Ponte JSON com a Extensão Desktop / Android */}
      <section className="rounded-xl border border-studio-border bg-studio-card p-4 sm:p-5">
        <h2 className="text-lg font-bold text-white">Ponte JSON com a Extensão (V1/V2)</h2>
        <p className="mt-1 text-xs text-slate-400">
          Importe presets criados na extensão do navegador ou no APK Android, ou exporte para levar
          de volta para o seu celular.
        </p>

        <div className="mt-4 flex flex-wrap gap-2">
          <input
            ref={jsonInputRef}
            type="file"
            accept=".json,application/json"
            className="sr-only"
            aria-label="Selecionar arquivo JSON de presets"
            onChange={(e) => {
              const file = e.target.files?.[0];
              if (!file) return;
              void file.text().then((txt) => handleImportRaw(txt));
              e.target.value = '';
            }}
          />

          <button
            type="button"
            onClick={() => jsonInputRef.current?.click()}
            className="inline-flex items-center gap-2 rounded-lg border border-studio-border bg-studio-bg px-3.5 py-2 text-sm font-semibold text-white hover:border-violet-400"
          >
            <Upload className="h-4 w-4" aria-hidden="true" />
            <span>Importar arquivo .JSON</span>
          </button>

          <button
            type="button"
            disabled={customPresets.length === 0}
            onClick={() => void handleExport()}
            className="inline-flex items-center gap-2 rounded-lg border border-cyan-400/50 bg-cyan-500/15 px-3.5 py-2 text-sm font-semibold text-cyan-200 hover:bg-cyan-500/25 disabled:opacity-40"
          >
            <Download className="h-4 w-4" aria-hidden="true" />
            <span>Exportar presets (.JSON)</span>
          </button>
        </div>

        <div className="mt-4 space-y-2">
          <label htmlFor="paste-preset-json" className="block text-xs font-medium text-slate-300">
            Ou cole aqui o conteúdo de <code>slowcore-presets.json</code>:
          </label>
          <textarea
            id="paste-preset-json"
            rows={6}
            placeholder='{"schemaVersion": 1, "app": "slowcore-studio", ...}'
            value={pastedJson}
            onChange={(e) => setPastedJson(e.target.value)}
            className="w-full rounded-lg border border-studio-border bg-studio-bg p-3 font-mono text-xs text-slate-200 placeholder:text-slate-600"
          />
          <button
            type="button"
            disabled={!pastedJson.trim()}
            onClick={() => void handleImportRaw(pastedJson)}
            className="rounded-lg bg-slate-700 px-3.5 py-1.5 text-xs font-semibold text-white hover:bg-slate-600 disabled:opacity-40"
          >
            Importar JSON colado
          </button>
        </div>

        {feedback && (
          <p
            role="status"
            className="mt-4 rounded-lg border border-emerald-500/40 bg-emerald-500/10 px-3 py-2 text-xs text-emerald-200"
          >
            {feedback}
          </p>
        )}
        {localError && (
          <p
            role="alert"
            className="mt-4 rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-200"
          >
            {localError}
          </p>
        )}
      </section>
    </div>
  );
}
