import {
  AMBIENCE_PRESET_IDS,
  AUDIO_LIMITS,
  CUSTOM_PRESET_FAMILIES,
  OFFICIAL_PRESETS,
  REVERB_ROOM_TYPES,
  combinedPresetLabel,
  getAmbienceChipStatus,
  getPresetById,
  getCustomSelectedAmbiences,
  getSelectedAmbiences,
  inferCustomPresetFamily,
  isSpeedPresetId,
  resolveCustomPresetFamily,
  type AmbiencePresetId,
  type AudioSettings,
  type AutoBpmRecommendation,
  type CustomPreset,
  type CustomPresetFamily,
  type PresetFamily,
  type PresetId,
  type ReverbRoomType,
} from '@slowcore/audio-presets';
import {
  Check,
  ChevronDown,
  ChevronUp,
  Download,
  Image as ImageIcon,
  Music2,
  Pencil,
  PlayCircle,
  Plus,
  SlidersHorizontal,
  Sparkles,
  Trash2,
  Upload,
} from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import type { JobItem, JobMode, OutputFormat, TrackItem, TrackWaveform } from '../types/studio.js';
import {
  CUSTOM_FAMILY_BADGE_STYLES,
  CUSTOM_FAMILY_LABELS,
  REVERB_LABELS_PT,
  STATUS_LABELS_PT,
  formatSeconds,
  getFamilyAccent,
} from '../utils/formatters.js';
import { WaveformPlayer } from './WaveformPlayer.js';

interface StudioWorkspaceProps {
  tracks: TrackItem[];
  selectedTrackId: string | null;
  onSelectTrack: (trackId: string) => void;
  onUploadFile: (file: File) => Promise<void>;
  uploadingTrack: boolean;
  onDeleteTrack: (trackId: string) => Promise<void>;
  waveform: TrackWaveform | null;
  waveformLoading: boolean;
  activeBpm: number | null;
  onAdjustBpmFactor: (factor: 0.5 | 2) => void;
  mode: JobMode;
  onChangeMode: (mode: JobMode) => void;
  settings: AudioSettings;
  onSelectPreset: (presetId: PresetId) => void;
  /** Fase 6: junta um ambiente ao preset de velocidade (null = sem ambiente). */
  onSelectAmbience?: (ambienceId: AmbiencePresetId | null) => void;
  onSelectCustomMode?: () => void;
  onUpdateManualSettings: (patch: Partial<AudioSettings>) => void;
  autoRecommendation: AutoBpmRecommendation | null;
  customPresets?: CustomPreset[];
  activeCustomPresetId?: string | null;
  /** Etapa 7.7: personalizado salvo de Slowed/Nightcore ativo (base da mistura). */
  customMixBase?: AudioSettings | null;
  editingCustomPreset?: CustomPreset | null;
  manualOpen?: boolean;
  onManualOpenChange?: (open: boolean) => void;
  onApplyCustomPreset?: (preset: CustomPreset) => void;
  onStartEditCustomPreset?: (preset: CustomPreset) => void;
  onCancelEditCustomPreset?: () => void;
  onSaveCustomPreset?: (name: string, family: CustomPresetFamily) => Promise<void>;
  onUpdateCustomPreset?: (
    presetId: string,
    name: string,
    family: CustomPresetFamily,
  ) => Promise<void>;
  outputFormat: OutputFormat;
  onChangeOutputFormat: (fmt: OutputFormat) => void;
  onStartRenderJob: () => Promise<void>;
  renderingJob: boolean;
  latestTrackJob: JobItem | null;
  getTrackAudioUrl: (trackId: string) => string;
  getJobAudioUrl: (jobId: string, download?: boolean) => string;
}

type FilterFamily = 'all' | PresetFamily;

interface SliderConfig {
  key: keyof Pick<
    AudioSettings,
    | 'speed'
    | 'pitchSemitones'
    | 'reverbWet'
    | 'bassBoostDb'
    | 'midGainDb'
    | 'trebleGainDb'
    | 'highPassHz'
    | 'lowPassHz'
    | 'saturation'
    | 'pan8dRateHz'
  >;
  limitKey: keyof typeof AUDIO_LIMITS;
  label: string;
  hint: string;
  step: number;
  format: (value: number) => string;
}

const SLIDER_FIELDS: readonly SliderConfig[] = [
  {
    key: 'speed',
    limitKey: 'speed',
    label: 'Velocidade',
    hint: 'Abaixo de 1.00x desacelera; acima de 1.00x acelera.',
    step: 0.01,
    format: (v) => `${v.toFixed(2)}x`,
  },
  {
    key: 'pitchSemitones',
    limitKey: 'pitchSemitones',
    label: 'Ajuste de tom (semitons)',
    hint: 'Permite subir ou descer o tom mantendo a velocidade.',
    step: 0.5,
    format: (v) => `${v > 0 ? '+' : ''}${v.toFixed(1)} st`,
  },
  {
    key: 'reverbWet',
    limitKey: 'reverbWet',
    label: 'Intensidade do Eco (Reverb)',
    hint: 'Quanto do ambiente de sala se mistura à música.',
    step: 0.02,
    format: (v) => `${Math.round(v * 100)}%`,
  },
  {
    key: 'bassBoostDb',
    limitKey: 'bassBoostDb',
    label: 'Graves (Bass Boost)',
    hint: 'Encorpa o subgrave sem saturar graças ao limiter.',
    step: 0.5,
    format: (v) => `${v > 0 ? '+' : ''}${v.toFixed(1)} dB`,
  },
  {
    key: 'midGainDb',
    limitKey: 'midGainDb',
    label: 'Médios (Voz e harmonia)',
    hint: 'Dá destaque ou recuo na região central da voz.',
    step: 0.5,
    format: (v) => `${v > 0 ? '+' : ''}${v.toFixed(1)} dB`,
  },
  {
    key: 'trebleGainDb',
    limitKey: 'trebleGainDb',
    label: 'Agudos (Brilho)',
    hint: 'Realça pratos e nitidez ou suaviza brilho.',
    step: 0.5,
    format: (v) => `${v > 0 ? '+' : ''}${v.toFixed(1)} dB`,
  },
  {
    key: 'highPassHz',
    limitKey: 'highPassHz',
    label: 'Corte de graves (High-Pass)',
    hint: 'Remove subgraves extremos para efeito rádio ou vinil.',
    step: 10,
    format: (v) => `${Math.round(v)} Hz`,
  },
  {
    key: 'lowPassHz',
    limitKey: 'lowPassHz',
    label: 'Anti-chiado / Abafamento (Low-Pass)',
    hint: 'Corta agudos ásperos ou simula som abafado/submerso.',
    step: 50,
    format: (v) => (v >= 1000 ? `${(v / 1000).toFixed(1)} kHz` : `${Math.round(v)} Hz`),
  },
  {
    key: 'saturation',
    limitKey: 'saturation',
    label: 'Calor analógico / Vinil',
    hint: 'Adiciona textura quente retrô sem clipping digital.',
    step: 0.05,
    format: (v) => `${Math.round(v * 100)}%`,
  },
  {
    key: 'pan8dRateHz',
    limitKey: 'pan8dRateHz',
    label: 'Velocidade da rotação 8D',
    hint: 'Frequência do giro espacial entre esquerda e direita.',
    step: 0.02,
    format: (v) => `${v.toFixed(2)} Hz`,
  },
];

const READY_PRESET_COUNT = OFFICIAL_PRESETS.filter((preset) => preset.id !== 'custom').length;

const FAMILY_FILTERS: Array<{ id: FilterFamily; label: string }> = [
  { id: 'all', label: 'Todos' },
  { id: 'slowed', label: 'Slowed' },
  { id: 'nightcore', label: 'Acelerados' },
  { id: 'atmospheric', label: 'Ambiente & EQ' },
];

export function StudioWorkspace({
  tracks,
  selectedTrackId,
  onSelectTrack,
  onUploadFile,
  uploadingTrack,
  onDeleteTrack,
  waveform,
  waveformLoading,
  activeBpm,
  onAdjustBpmFactor,
  mode,
  onChangeMode,
  settings,
  onSelectPreset,
  onSelectAmbience,
  onSelectCustomMode,
  onUpdateManualSettings,
  autoRecommendation,
  customPresets = [],
  activeCustomPresetId = null,
  customMixBase = null,
  editingCustomPreset = null,
  manualOpen: controlledManualOpen,
  onManualOpenChange,
  onApplyCustomPreset,
  onStartEditCustomPreset,
  onCancelEditCustomPreset,
  onSaveCustomPreset,
  onUpdateCustomPreset,
  outputFormat,
  onChangeOutputFormat,
  onStartRenderJob,
  renderingJob,
  latestTrackJob,
  getTrackAudioUrl,
  getJobAudioUrl,
}: StudioWorkspaceProps) {
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const [dragOver, setDragOver] = useState(false);
  const [familyFilter, setFamilyFilter] = useState<FilterFamily>('all');
  const [internalManualOpen, setInternalManualOpen] = useState(false);
  const [presetFormName, setPresetFormName] = useState('');
  const [presetFormFamily, setPresetFormFamily] = useState<CustomPresetFamily>(() =>
    inferCustomPresetFamily(settings),
  );
  const [presetSaving, setPresetSaving] = useState(false);
  const [presetFeedback, setPresetFeedback] = useState<string | null>(null);

  const manualOpen = controlledManualOpen ?? internalManualOpen;
  function toggleManualOpen(): void {
    const next = !manualOpen;
    if (onManualOpenChange) {
      onManualOpenChange(next);
    } else {
      setInternalManualOpen(next);
    }
  }

  useEffect(() => {
    if (editingCustomPreset) {
      setPresetFormName(editingCustomPreset.name);
      setPresetFormFamily(resolveCustomPresetFamily(editingCustomPreset));
      setPresetFeedback(null);
    }
  }, [editingCustomPreset]);

  const selectedTrack = tracks.find((t) => t.id === selectedTrackId) ?? null;
  const activeOfficial = OFFICIAL_PRESETS.find((p) => p.id === settings.presetId);
  const activeSavedPreset =
    settings.enabled && settings.presetId === 'custom' && activeCustomPresetId
      ? customPresets.find((p) => p.id === activeCustomPresetId) ?? null
      : null;
  const activeFamily: PresetFamily = activeOfficial?.family ?? 'slowed';
  const accent = getFamilyAccent(activeFamily);

  const visiblePresets = OFFICIAL_PRESETS.filter((preset) =>
    familyFilter === 'all' ? true : preset.family === familyFilter,
  );
  const visibleCustomPresets = customPresets.filter((preset) =>
    familyFilter === 'all' ? true : resolveCustomPresetFamily(preset) === familyFilter,
  );
  const isFreeCustomActive =
    settings.enabled && settings.presetId === 'custom' && !activeSavedPreset;
  const speedPresetId = isSpeedPresetId(settings.presetId) ? settings.presetId : null;
  // Etapa 7.7: também com um personalizado salvo de Slowed/Nightcore (customMixBase)
  const showMixRow =
    Boolean(onSelectAmbience) &&
    settings.enabled &&
    (speedPresetId !== null || (settings.presetId === 'custom' && customMixBase !== null));
  // Fase 7: até 2 ambientes, na ordem fixa dos grupos
  const selectedAmbiences = !showMixRow
    ? []
    : speedPresetId !== null
      ? getSelectedAmbiences(settings)
      : customMixBase
        ? getCustomSelectedAmbiences(settings, customMixBase) ?? []
        : [];
  const mixLabel =
    selectedAmbiences.length === 0
      ? ''
      : speedPresetId !== null
        ? combinedPresetLabel(
            speedPresetId,
            selectedAmbiences[0] ?? null,
            selectedAmbiences[1] ?? null,
          )
        : [
            activeSavedPreset?.name ?? 'Personalizado',
            ...selectedAmbiences.map((id) => getPresetById(id).shortLabel),
          ].join(' + ');

  async function handleSaveOrUpdateInlinePreset(e: React.FormEvent) {
    e.preventDefault();
    const trimmed = presetFormName.trim();
    if (!trimmed) return;
    setPresetSaving(true);
    setPresetFeedback(null);
    try {
      if (editingCustomPreset && onUpdateCustomPreset) {
        await onUpdateCustomPreset(editingCustomPreset.id, trimmed, presetFormFamily);
        setPresetFeedback(`Preset "${trimmed}" atualizado.`);
        setPresetFormName('');
      } else if (onSaveCustomPreset) {
        await onSaveCustomPreset(trimmed, presetFormFamily);
        setPresetFeedback(`Preset "${trimmed}" salvo.`);
        setPresetFormName('');
      }
    } finally {
      setPresetSaving(false);
    }
  }

  const processedAudioUrl =
    latestTrackJob && latestTrackJob.status === 'completed'
      ? getJobAudioUrl(latestTrackJob.id, false)
      : null;

  async function handleFileSelection(files: FileList | null) {
    const file = files?.[0];
    if (!file) return;
    await onUploadFile(file);
  }

  return (
    <div className="grid grid-cols-1 gap-6 lg:grid-cols-[320px,minmax(0,1fr)]">
      {/* Coluna Esquerda: Biblioteca Local */}
      <aside
        aria-label="Biblioteca de músicas locais"
        className="flex min-w-0 flex-col gap-4 rounded-xl border border-studio-border bg-studio-card p-4"
      >
        <div>
          <h2 className="text-base font-semibold text-white">Biblioteca Local</h2>
          <p className="text-xs text-slate-400">
            Envie músicas do seu PC para analisar o BPM e testar antes de exportar.
          </p>
        </div>

        <div
          onDragOver={(e) => {
            e.preventDefault();
            setDragOver(true);
          }}
          onDragLeave={() => setDragOver(false)}
          onDrop={(e) => {
            e.preventDefault();
            setDragOver(false);
            void handleFileSelection(e.dataTransfer.files);
          }}
          className={`rounded-xl border-2 border-dashed p-4 text-center transition ${
            dragOver
              ? 'border-violet-400 bg-violet-500/10'
              : 'border-studio-border bg-studio-bg/70'
          }`}
        >
          <input
            ref={fileInputRef}
            type="file"
            accept=".mp3,.wav,.flac,.ogg,.m4a,.aac,.opus"
            className="sr-only"
            aria-label="Selecionar arquivo de áudio do computador"
            onChange={(e) => {
              void handleFileSelection(e.target.files);
              e.target.value = '';
            }}
          />
          <Upload className="mx-auto mb-2 h-6 w-6 text-violet-400" aria-hidden="true" />
          <p className="text-xs text-slate-300">
            Arraste `.mp3`, `.wav`, `.flac` ou `.ogg` aqui
          </p>
          <button
            type="button"
            disabled={uploadingTrack}
            onClick={() => fileInputRef.current?.click()}
            className="mt-3 inline-flex items-center gap-2 rounded-lg bg-violet-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-violet-500 disabled:opacity-50"
          >
            <Music2 className="h-3.5 w-3.5" aria-hidden="true" />
            <span>{uploadingTrack ? 'Analisando faixa...' : 'Escolher música do PC'}</span>
          </button>
        </div>

        <div className="flex items-center justify-between text-xs text-slate-400">
          <span>Faixas salvas ({tracks.length})</span>
        </div>

        {tracks.length === 0 ? (
          <div className="rounded-lg border border-studio-border bg-studio-bg/60 p-4 text-center text-xs text-slate-400">
            Nenhuma música na biblioteca ainda. Envie uma faixa acima ou escaneie uma pasta na aba
            <strong className="text-slate-200"> Fila em Lote</strong>.
          </div>
        ) : (
          <ul className="flex max-h-[420px] flex-col gap-2 overflow-y-auto pr-1">
            {tracks.map((track) => {
              const selected = track.id === selectedTrackId;
              return (
                <li key={track.id}>
                  <div
                    className={`flex items-start justify-between gap-2 rounded-lg border p-2.5 transition ${
                      selected
                        ? 'border-violet-400/70 bg-violet-500/15'
                        : 'border-studio-border bg-studio-bg/60 hover:border-slate-500'
                    }`}
                  >
                    <button
                      type="button"
                      onClick={() => onSelectTrack(track.id)}
                      className="min-w-0 flex-1 text-left"
                    >
                      <p className="truncate text-sm font-medium text-white">{track.title}</p>
                      <p className="truncate text-xs text-slate-400">
                        {track.artist || track.originalFilename}
                      </p>
                      <div className="mt-1.5 flex flex-wrap items-center gap-1.5 text-[11px] text-slate-300">
                        <span>{formatSeconds(track.durationSeconds)}</span>
                        {track.detectedBpm && (
                          <span className="rounded bg-slate-800 px-1.5 py-0.5 font-medium">
                            {Math.round(track.detectedBpm)} BPM
                          </span>
                        )}
                        {track.hasCoverArt && (
                          <span className="inline-flex items-center gap-1 rounded bg-emerald-500/15 px-1.5 py-0.5 text-emerald-300">
                            <ImageIcon className="h-3 w-3" aria-hidden="true" />
                            Capa
                          </span>
                        )}
                      </div>
                    </button>

                    <button
                      type="button"
                      aria-label={`Excluir faixa ${track.title}`}
                      onClick={() => void onDeleteTrack(track.id)}
                      className="rounded-md p-1.5 text-slate-400 hover:bg-rose-500/15 hover:text-rose-300"
                    >
                      <Trash2 className="h-4 w-4" aria-hidden="true" />
                    </button>
                  </div>
                </li>
              );
            })}
          </ul>
        )}
      </aside>

      {/* Coluna Principal: Mesa de Áudio e Exportação */}
      <div className="flex min-w-0 flex-col gap-5">
        <section className="rounded-xl border border-studio-border bg-studio-card p-4 sm:p-5">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
            <div className="min-w-0">
              <h2 className="truncate text-lg font-bold text-white">
                {selectedTrack ? selectedTrack.title : 'Selecione ou envie uma faixa'}
              </h2>
              <p className="truncate text-xs text-slate-400">
                {selectedTrack
                  ? `${selectedTrack.artist || 'Artista não informado'}${
                      selectedTrack.album ? ` · ${selectedTrack.album}` : ''
                    }`
                  : 'Escolha uma música na Biblioteca Local à esquerda para começar.'}
              </p>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <span className="rounded-lg border border-studio-border bg-studio-bg px-3 py-1.5 text-xs font-medium text-slate-200">
                Ritmo (BPM):{' '}
                <strong>{activeBpm ? `~${Math.round(activeBpm)} BPM` : 'Não detectado'}</strong>
              </span>
              <button
                type="button"
                disabled={!activeBpm}
                onClick={() => onAdjustBpmFactor(0.5)}
                title="Corrigir BPM detectado em dobro"
                className="rounded-lg border border-studio-border bg-studio-bg px-2.5 py-1.5 text-xs font-semibold text-slate-200 hover:border-violet-400 disabled:opacity-40"
              >
                ÷2
              </button>
              <button
                type="button"
                disabled={!activeBpm}
                onClick={() => onAdjustBpmFactor(2)}
                title="Corrigir BPM detectado pela metade"
                className="rounded-lg border border-studio-border bg-studio-bg px-2.5 py-1.5 text-xs font-semibold text-slate-200 hover:border-violet-400 disabled:opacity-40"
              >
                ×2
              </button>
            </div>
          </div>

          <WaveformPlayer
            waveform={waveform}
            waveformLoading={waveformLoading}
            originalAudioUrl={selectedTrack ? getTrackAudioUrl(selectedTrack.id) : null}
            processedAudioUrl={processedAudioUrl}
            trackTitle={selectedTrack?.title ?? null}
            family={activeFamily}
            fallbackDurationSeconds={selectedTrack?.durationSeconds ?? null}
          />
        </section>

        {/* Modo Automático vs Manual + Explicação */}
        <section className="rounded-xl border border-studio-border bg-studio-card p-4 sm:p-5">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
            <div>
              <h3 className="text-sm font-semibold text-white">Modo de calibração</h3>
              <p className="text-xs text-slate-400">
                No modo Automático, a velocidade e o eco se adaptam ao BPM da música com segurança.
              </p>
            </div>

            <div
              role="group"
              aria-label="Escolher modo Automático ou Manual"
              className="inline-flex rounded-lg border border-studio-border bg-studio-bg p-1 text-xs font-semibold"
            >
              <button
                type="button"
                onClick={() => onChangeMode('auto')}
                className={`inline-flex items-center gap-1.5 rounded-md px-3 py-1.5 transition ${
                  mode === 'auto' ? 'bg-violet-600 text-white' : 'text-slate-300 hover:text-white'
                }`}
              >
                <Sparkles className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Automático (recomendado)</span>
              </button>
              <button
                type="button"
                onClick={() => onChangeMode('manual')}
                className={`inline-flex items-center gap-1.5 rounded-md px-3 py-1.5 transition ${
                  mode === 'manual' ? 'bg-slate-700 text-white' : 'text-slate-300 hover:text-white'
                }`}
              >
                <SlidersHorizontal className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Manual</span>
              </button>
            </div>
          </div>

          {mode === 'auto' && autoRecommendation && (
            <div className="mb-4 rounded-lg border border-violet-500/30 bg-violet-500/10 px-3.5 py-2.5 text-xs text-violet-100">
              <strong className="font-semibold">Calibração automática: </strong>
              {autoRecommendation.explanation}
            </div>
          )}

          {/* Filtros de presets */}
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <h3 className="text-sm font-semibold text-white">Presets rápidos ({READY_PRESET_COUNT} oficiais + Personalizado)</h3>
            <div className="flex flex-wrap gap-1.5">
              {FAMILY_FILTERS.map((filter) => (
                <button
                  key={filter.id}
                  type="button"
                  onClick={() => setFamilyFilter(filter.id)}
                  className={`rounded-full border px-2.5 py-1 text-xs font-medium transition ${
                    familyFilter === filter.id
                      ? 'border-violet-400 bg-violet-500/20 text-white'
                      : 'border-studio-border bg-studio-bg text-slate-300 hover:text-white'
                  }`}
                >
                  {filter.label}
                </button>
              ))}
            </div>
          </div>

          <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2 xl:grid-cols-3">
            {visiblePresets.map((preset) => {
              const selected = settings.presetId === preset.id;
              const presetAccent = getFamilyAccent(preset.family);
              return (
                <button
                  key={preset.id}
                  type="button"
                  onClick={() => onSelectPreset(preset.id)}
                  aria-pressed={selected}
                  className={`flex flex-col items-start gap-1 rounded-xl border p-3 text-left transition ${
                    selected
                      ? presetAccent.borderActive
                      : 'border-studio-border bg-studio-bg/70 hover:border-slate-500'
                  }`}
                >
                  <div className="flex w-full items-center justify-between gap-2">
                    <span className="text-sm font-semibold text-white">{preset.label}</span>
                    {selected && (
                      <span
                        className={`rounded-full border px-2 py-0.5 text-[10px] font-semibold ${presetAccent.badge}`}
                      >
                        Ativo
                      </span>
                    )}
                  </div>
                  <p className="text-xs leading-relaxed text-slate-400">{preset.description}</p>
                </button>
              );
            })}

            {onSelectCustomMode && (familyFilter === 'all' || isFreeCustomActive) && (
              <button
                type="button"
                onClick={onSelectCustomMode}
                aria-pressed={isFreeCustomActive}
                className={`flex flex-col items-start gap-1 rounded-xl border p-3 text-left transition ${
                  isFreeCustomActive
                    ? 'border-fuchsia-400/80 bg-fuchsia-500/15'
                    : 'border-dashed border-studio-border bg-studio-bg/60 hover:border-fuchsia-400/60'
                }`}
              >
                <div className="flex w-full items-center justify-between gap-2">
                  <span className="text-sm font-semibold text-white">Personalizado</span>
                  {isFreeCustomActive && (
                    <span className="rounded-full border border-fuchsia-400/40 bg-fuchsia-500/20 px-2 py-0.5 text-[10px] font-semibold text-fuchsia-200">
                      Ativo
                    </span>
                  )}
                </div>
                <p className="text-xs leading-relaxed text-slate-400">
                  {isFreeCustomActive
                    ? `Ajuste manual livre (${settings.speed.toFixed(2)}x · ${REVERB_LABELS_PT[settings.reverbRoom]}).`
                    : 'Abre o Ajuste fino (Manual) para personalizar velocidade, tom, eco e EQ.'}
                </p>
              </button>
            )}
          </div>

          {showMixRow && onSelectAmbience && (
            <div
              role="group"
              aria-label="Misturar com ambiente"
              className="mt-4 rounded-xl border border-studio-border bg-studio-bg/60 p-3"
            >
              <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
                <h4 className="text-xs font-semibold uppercase tracking-wider text-slate-300">
                  Misturar com ambiente{' '}
                  <span className="font-normal normal-case tracking-normal text-slate-500">
                    (até 2)
                  </span>
                </h4>
                {selectedAmbiences.length > 0 && (
                  <span
                    data-testid="mix-label"
                    className="rounded-full border border-violet-400/40 bg-violet-500/15 px-2 py-0.5 text-[11px] font-semibold text-violet-100"
                  >
                    {mixLabel}
                  </span>
                )}
              </div>
              <div className="flex flex-wrap gap-1.5">
                {([null, ...AMBIENCE_PRESET_IDS] as const).map((ambienceId) => {
                  const chip =
                    ambienceId === null
                      ? { active: selectedAmbiences.length === 0, disabled: false, reason: null }
                      : getAmbienceChipStatus(selectedAmbiences, ambienceId);
                  const preset = ambienceId === null ? null : getPresetById(ambienceId);
                  return (
                    <button
                      key={ambienceId ?? 'none'}
                      type="button"
                      aria-pressed={chip.active}
                      aria-disabled={chip.disabled || undefined}
                      title={
                        chip.reason ??
                        (preset
                          ? preset.description
                          : customMixBase
                            ? 'Sem ambiente: volta ao seu personalizado'
                            : 'Sem ambiente: só a velocidade do preset')
                      }
                      onClick={() => {
                        if (!chip.disabled) onSelectAmbience(ambienceId);
                      }}
                      className={`rounded-lg border px-2.5 py-1.5 text-xs font-semibold transition ${
                        chip.active
                          ? 'border-violet-400 bg-violet-500/20 text-violet-50'
                          : chip.disabled
                            ? 'cursor-not-allowed border-studio-border bg-studio-bg text-slate-500 opacity-40'
                            : 'border-studio-border bg-studio-bg text-slate-300 hover:text-white'
                      }`}
                    >
                      {preset ? preset.shortLabel : 'Nenhum'}
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {customPresets.length > 0 && onApplyCustomPreset && (
            <div className="mt-4 border-t border-studio-border/80 pt-3.5">
              <div className="mb-2.5 flex items-center justify-between gap-2">
                <h4 className="text-xs font-semibold uppercase tracking-wider text-slate-300">
                  Seus presets salvos ({visibleCustomPresets.length})
                </h4>
              </div>

              {visibleCustomPresets.length === 0 ? (
                <p className="rounded-lg border border-studio-border bg-studio-bg/60 px-3 py-2 text-xs text-slate-400">
                  Nenhum preset personalizado salvo nesta categoria.
                </p>
              ) : (
                <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                  {visibleCustomPresets.map((preset) => {
                    const family = resolveCustomPresetFamily(preset);
                    const isSavedActive =
                      settings.enabled &&
                      settings.presetId === 'custom' &&
                      activeSavedPreset?.id === preset.id;
                    const isEditing = editingCustomPreset?.id === preset.id;

                    return (
                      <div
                        key={preset.id}
                        className={`flex items-center justify-between gap-2 rounded-xl border p-2.5 transition ${
                          isSavedActive
                            ? 'border-violet-400/80 bg-violet-500/15'
                            : 'border-studio-border bg-studio-bg/70 hover:border-slate-500'
                        }`}
                      >
                        <button
                          type="button"
                          aria-pressed={isSavedActive}
                          onClick={() => onApplyCustomPreset(preset)}
                          className="min-w-0 flex-1 text-left"
                        >
                          <div className="flex flex-wrap items-center gap-1.5">
                            <span className="truncate text-sm font-semibold text-white">
                              {preset.name}
                            </span>
                            <span
                              className={`rounded-full border px-2 py-0.5 text-[10px] font-medium ${CUSTOM_FAMILY_BADGE_STYLES[family]}`}
                            >
                              {CUSTOM_FAMILY_LABELS[family]}
                            </span>
                            {isSavedActive && (
                              <span className="rounded-full border border-violet-400/40 bg-violet-500/25 px-2 py-0.5 text-[10px] font-semibold text-violet-100">
                                Ativo
                              </span>
                            )}
                            {isEditing && (
                              <span className="rounded-full border border-amber-400/40 bg-amber-500/20 px-2 py-0.5 text-[10px] font-semibold text-amber-200">
                                Editando
                              </span>
                            )}
                          </div>
                          <p className="mt-0.5 text-[11px] text-slate-400">
                            {preset.settings.speed.toFixed(2)}x · Eco{' '}
                            {Math.round(preset.settings.reverbWet * 100)}%
                          </p>
                        </button>

                        {onStartEditCustomPreset && (
                          <button
                            type="button"
                            aria-label={`Alterar preset ${preset.name}`}
                            onClick={() => onStartEditCustomPreset(preset)}
                            className="inline-flex shrink-0 items-center gap-1 rounded-lg border border-studio-border bg-studio-card px-2.5 py-1.5 text-xs font-medium text-slate-200 hover:border-violet-400 hover:text-white"
                          >
                            <Pencil className="h-3.5 w-3.5" aria-hidden="true" />
                            <span>Alterar</span>
                          </button>
                        )}
                      </div>
                    );
                  })}
                </div>
              )}
            </div>
          )}

          {/* Ajuste fino (Manual) */}
          <div className="mt-4 border-t border-studio-border pt-4">
            <button
              type="button"
              aria-expanded={manualOpen}
              onClick={toggleManualOpen}
              className="flex w-full items-center justify-between rounded-lg border border-studio-border bg-studio-bg px-3.5 py-2.5 text-sm font-semibold text-white hover:border-slate-500"
            >
              <span>
                Ajuste fino (Manual) · Velocidade {settings.speed.toFixed(2)}x · Eco{' '}
                {Math.round(settings.reverbWet * 100)}%
              </span>
              {manualOpen ? (
                <ChevronUp className="h-4 w-4 text-slate-300" aria-hidden="true" />
              ) : (
                <ChevronDown className="h-4 w-4 text-slate-300" aria-hidden="true" />
              )}
            </button>

            {manualOpen && (
              <div className="mt-4 space-y-4 rounded-xl border border-studio-border bg-studio-bg/70 p-4">
                <div className="flex flex-wrap gap-4">
                  <label className="inline-flex cursor-pointer items-center gap-2 text-xs text-slate-200">
                    <input
                      type="checkbox"
                      checked={settings.preservePitch}
                      onChange={(e) => onUpdateManualSettings({ preservePitch: e.target.checked })}
                      className="h-4 w-4 rounded border-slate-600 bg-studio-card"
                    />
                    <span>Preservar tom original (desmarque para efeito fita clássico)</span>
                  </label>

                  <label className="inline-flex cursor-pointer items-center gap-2 text-xs text-slate-200">
                    <input
                      type="checkbox"
                      checked={settings.pan8dEnabled}
                      onChange={(e) => onUpdateManualSettings({ pan8dEnabled: e.target.checked })}
                      className="h-4 w-4 rounded border-slate-600 bg-studio-card"
                    />
                    <span>Ativar rotação espacial 8D</span>
                  </label>
                </div>

                <div>
                  <label
                    htmlFor="studio-reverb-room"
                    className="mb-1 block text-xs font-medium text-slate-300"
                  >
                    Ambiente do Eco (Reverb)
                  </label>
                  <select
                    id="studio-reverb-room"
                    value={settings.reverbRoom}
                    onChange={(e) =>
                      onUpdateManualSettings({
                        reverbRoom: e.target.value as ReverbRoomType,
                        reverbWet:
                          e.target.value === 'none'
                            ? 0
                            : settings.reverbWet > 0
                              ? settings.reverbWet
                              : 0.3,
                      })
                    }
                    className="w-full rounded-lg border border-studio-border bg-studio-card px-3 py-2 text-sm text-white sm:w-72"
                  >
                    {REVERB_ROOM_TYPES.map((room) => (
                      <option key={room} value={room}>
                        {REVERB_LABELS_PT[room]}
                      </option>
                    ))}
                  </select>
                </div>

                <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
                  {SLIDER_FIELDS.map((field) => {
                    const bounds = AUDIO_LIMITS[field.limitKey];
                    const value = settings[field.key];
                    return (
                      <div key={field.key} className="space-y-1">
                        <div className="flex items-center justify-between text-xs">
                          <label htmlFor={`slider-${field.key}`} className="font-medium text-slate-200">
                            {field.label}
                          </label>
                          <span className={`font-mono font-semibold ${accent.textAccent}`}>
                            {field.format(value)}
                          </span>
                        </div>
                        <input
                          id={`slider-${field.key}`}
                          type="range"
                          min={bounds.min}
                          max={bounds.max}
                          step={field.step}
                          value={value}
                          onChange={(e) =>
                            onUpdateManualSettings({ [field.key]: Number(e.target.value) })
                          }
                          className="w-full cursor-pointer"
                        />
                        <p className="text-[11px] text-slate-400">{field.hint}</p>
                      </div>
                    );
                  })}
                </div>

                {(onSaveCustomPreset || editingCustomPreset) && (
                  <form
                    onSubmit={(e) => void handleSaveOrUpdateInlinePreset(e)}
                    className="space-y-2.5 rounded-xl border border-violet-500/35 bg-studio-card/90 p-3.5"
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <p className="text-xs font-semibold text-white">
                        {editingCustomPreset
                          ? `Editando preset "${editingCustomPreset.name}"`
                          : 'Salvar ajuste atual como preset personalizado'}
                      </p>
                      {presetFeedback && (
                        <span className="text-[11px] font-medium text-emerald-300">
                          {presetFeedback}
                        </span>
                      )}
                    </div>

                    <div className="grid grid-cols-1 gap-2 sm:grid-cols-[minmax(0,1fr),150px,auto,auto]">
                      <input
                        type="text"
                        maxLength={60}
                        aria-label="Nome do preset na mesa de áudio"
                        placeholder="Nome do preset (ex.: Slowed Favorito)"
                        value={presetFormName}
                        onChange={(e) => setPresetFormName(e.target.value)}
                        className="min-w-0 rounded-lg border border-studio-border bg-studio-bg px-3 py-1.5 text-xs text-white placeholder:text-slate-500"
                      />
                      <select
                        aria-label="Categoria do preset na mesa de áudio"
                        value={presetFormFamily}
                        onChange={(e) =>
                          setPresetFormFamily(e.target.value as CustomPresetFamily)
                        }
                        className="rounded-lg border border-studio-border bg-studio-bg px-2.5 py-1.5 text-xs text-white"
                      >
                        {CUSTOM_PRESET_FAMILIES.map((family) => (
                          <option key={family} value={family}>
                            {CUSTOM_FAMILY_LABELS[family]}
                          </option>
                        ))}
                      </select>

                      <button
                        type="submit"
                        disabled={presetSaving || !presetFormName.trim()}
                        className="inline-flex items-center justify-center gap-1.5 rounded-lg bg-violet-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-violet-500 disabled:opacity-40"
                      >
                        {editingCustomPreset ? (
                          <Check className="h-3.5 w-3.5" aria-hidden="true" />
                        ) : (
                          <Plus className="h-3.5 w-3.5" aria-hidden="true" />
                        )}
                        <span>
                          {editingCustomPreset ? 'Salvar alterações' : 'Salvar preset'}
                        </span>
                      </button>

                      {editingCustomPreset && onCancelEditCustomPreset && (
                        <button
                          type="button"
                          onClick={() => {
                            onCancelEditCustomPreset();
                            setPresetFormName('');
                          }}
                          className="rounded-lg border border-studio-border bg-studio-bg px-3 py-1.5 text-xs text-slate-300 hover:text-white"
                        >
                          Cancelar
                        </button>
                      )}
                    </div>
                  </form>
                )}
              </div>
            )}
          </div>
        </section>

        {/* Exportação da Faixa Selecionada */}
        <section className="rounded-xl border border-studio-border bg-studio-card p-4 sm:p-5">
          <div className="flex flex-wrap items-center justify-between gap-4">
            <div className="space-y-1">
              <h3 className="text-sm font-semibold text-white">Exportar faixa em qualidade de estúdio</h3>
              <p className="text-xs text-slate-400">
                Normalização automática em <strong>-14 LUFS</strong> com Brickwall Limiter e
                preservação de tags/capa originais.
              </p>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <label htmlFor="export-format" className="sr-only">
                Formato de saída
              </label>
              <select
                id="export-format"
                value={outputFormat}
                onChange={(e) => onChangeOutputFormat(e.target.value as OutputFormat)}
                className="rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white"
              >
                <option value="mp3">MP3 320 kbps (capa + ID3)</option>
                <option value="flac">FLAC sem perdas (capa + tags)</option>
                <option value="wav">WAV 16-bit PCM (estúdio)</option>
              </select>

              <button
                type="button"
                disabled={!selectedTrack || renderingJob}
                onClick={() => void onStartRenderJob()}
                className={`inline-flex items-center gap-2 rounded-lg px-4 py-2 text-sm font-semibold transition disabled:cursor-not-allowed disabled:opacity-40 ${accent.buttonPrimary}`}
              >
                <PlayCircle className="h-4 w-4" aria-hidden="true" />
                <span>{renderingJob ? 'Processando...' : 'Processar e salvar faixa'}</span>
              </button>
            </div>
          </div>

          {latestTrackJob && (
            <div className="mt-4 rounded-lg border border-studio-border bg-studio-bg/80 p-3">
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                <span className="font-medium text-slate-200">
                  Última exportação desta faixa: <strong>{STATUS_LABELS_PT[latestTrackJob.status]}</strong>{' '}
                  ({latestTrackJob.progress}%)
                </span>

                {latestTrackJob.status === 'completed' && (
                  <a
                    href={getJobAudioUrl(latestTrackJob.id, true)}
                    download
                    className="inline-flex items-center gap-1.5 rounded-lg border border-emerald-400/50 bg-emerald-500/15 px-3 py-1 font-semibold text-emerald-200 hover:bg-emerald-500/25"
                  >
                    <Download className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>Baixar arquivo pronto ({latestTrackJob.outputFormat.toUpperCase()})</span>
                  </a>
                )}
              </div>

              <div className="mt-2 h-2 w-full overflow-hidden rounded-full bg-slate-800">
                <div
                  style={{ width: `${latestTrackJob.progress}%` }}
                  className={`h-full transition-all ${
                    latestTrackJob.status === 'failed'
                      ? 'bg-rose-500'
                      : latestTrackJob.status === 'completed'
                        ? 'bg-emerald-400'
                        : 'bg-violet-500'
                  }`}
                />
              </div>

              {latestTrackJob.errorMessage && (
                <p className="mt-2 text-xs text-rose-300">{latestTrackJob.errorMessage}</p>
              )}
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
