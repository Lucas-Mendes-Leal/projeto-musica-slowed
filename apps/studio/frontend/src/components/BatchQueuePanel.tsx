import {
  AMBIENCE_PRESET_IDS,
  OFFICIAL_PRESETS,
  canCombineAmbiences,
  combinePresets,
  getPresetById,
  isAmbiencePresetId,
  isSpeedPresetId,
  type AmbiencePresetId,
  type AudioSettings,
  type PresetId,
} from '@slowcore/audio-presets';
import {
  Ban,
  CheckCircle2,
  Download,
  FolderSearch,
  Image as ImageIcon,
  Layers,
  Play,
  RefreshCw,
} from 'lucide-react';
import { useState } from 'react';
import type {
  BatchScanResponse,
  BatchStatusResponse,
  JobItem,
  JobMode,
  OutputFormat,
} from '../types/studio.js';
import { STATUS_LABELS_PT, basenameFromPath, formatSeconds } from '../utils/formatters.js';

interface BatchQueuePanelProps {
  currentSettings: AudioSettings;
  onScanFolder: (sourceDir: string, recursive: boolean) => Promise<BatchScanResponse>;
  scanResult: BatchScanResponse | null;
  scanning: boolean;
  onStartBatch: (payload: {
    sourceDir: string;
    outputDir: string;
    recursive: boolean;
    mode: JobMode;
    settings: AudioSettings;
    outputFormat: OutputFormat;
    preserveMetadata: boolean;
  }) => Promise<void>;
  startingBatch: boolean;
  activeBatch: BatchStatusResponse | null;
  onCancelBatch: (batchId: string) => Promise<void>;
  jobsHistory: JobItem[];
  onCancelSingleJob: (jobId: string) => Promise<void>;
  onRefreshJobs: () => Promise<void>;
  getJobAudioUrl: (jobId: string, download?: boolean) => string;
}

export function BatchQueuePanel({
  currentSettings,
  onScanFolder,
  scanResult,
  scanning,
  onStartBatch,
  startingBatch,
  activeBatch,
  onCancelBatch,
  jobsHistory,
  onCancelSingleJob,
  onRefreshJobs,
  getJobAudioUrl,
}: BatchQueuePanelProps) {
  const [sourceDir, setSourceDir] = useState('');
  const [outputDir, setOutputDir] = useState('');
  const [recursive, setRecursive] = useState(false);
  const [mode, setMode] = useState<JobMode>('auto');
  const [selectedPresetId, setSelectedPresetId] = useState<PresetId>(currentSettings.presetId);
  const [outputFormat, setOutputFormat] = useState<OutputFormat>('mp3');
  const [preserveMetadata, setPreserveMetadata] = useState(true);

  const [selectedAmbienceId, setSelectedAmbienceId] = useState<AmbiencePresetId | null>(
    currentSettings.ambienceId ?? null,
  );
  // Fase 7: segundo ambiente opcional (outro grupo e par que combine)
  const [selectedSecondAmbienceId, setSelectedSecondAmbienceId] =
    useState<AmbiencePresetId | null>(currentSettings.secondAmbienceId ?? null);
  // Fase 6: ambiente só combina com preset de velocidade (Slowed, Nightcore...)
  const canMix = isSpeedPresetId(selectedPresetId);
  const baseSettings =
    selectedPresetId === currentSettings.presetId
      ? currentSettings
      : OFFICIAL_PRESETS.find((p) => p.id === selectedPresetId)?.settings ?? currentSettings;
  const chosenSettings =
    canMix && selectedAmbienceId !== null
      ? combinePresets(selectedPresetId, selectedAmbienceId, selectedSecondAmbienceId)
      : canMix && selectedPresetId === currentSettings.presetId && currentSettings.ambienceId
        ? getPresetById(selectedPresetId).settings
        : baseSettings;

  async function handleScan(e: React.FormEvent) {
    e.preventDefault();
    if (!sourceDir.trim()) return;
    await onScanFolder(sourceDir.trim(), recursive);
  }

  async function handleStartBatch() {
    if (!sourceDir.trim() || !outputDir.trim()) return;
    await onStartBatch({
      sourceDir: sourceDir.trim(),
      outputDir: outputDir.trim(),
      recursive,
      mode,
      settings: chosenSettings,
      outputFormat,
      preserveMetadata,
    });
  }

  return (
    <div className="space-y-6">
      {/* Formulário de Pasta Local */}
      <section className="rounded-xl border border-studio-border bg-studio-card p-4 sm:p-5">
        <div className="mb-4">
          <h2 className="text-lg font-bold text-white">Processamento em Lote por Pasta</h2>
          <p className="text-xs text-slate-400">
            Aponte uma pasta local do PC para analisar e transformar várias músicas de uma só vez,
            mantendo título, artista, álbum e capa.
          </p>
        </div>

        <form onSubmit={(e) => void handleScan(e)} className="grid grid-cols-1 gap-4 md:grid-cols-2">
          <div>
            <label htmlFor="batch-source-dir" className="mb-1 block text-xs font-medium text-slate-200">
              Pasta com as músicas originais
            </label>
            <input
              id="batch-source-dir"
              type="text"
              placeholder="Ex.: D:\Musicas\MinhasFaixas"
              value={sourceDir}
              onChange={(e) => setSourceDir(e.target.value)}
              className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white placeholder:text-slate-500"
            />
          </div>

          <div>
            <label htmlFor="batch-output-dir" className="mb-1 block text-xs font-medium text-slate-200">
              Pasta para salvar as versões prontas
            </label>
            <input
              id="batch-output-dir"
              type="text"
              placeholder="Ex.: D:\Musicas\SlowedExportadas"
              value={outputDir}
              onChange={(e) => setOutputDir(e.target.value)}
              className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white placeholder:text-slate-500"
            />
          </div>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3 md:col-span-2">
            <div>
              <label htmlFor="batch-preset" className="mb-1 block text-xs font-medium text-slate-200">
                Preset do lote
              </label>
              <select
                id="batch-preset"
                value={selectedPresetId}
                onChange={(e) => setSelectedPresetId(e.target.value as PresetId)}
                className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white"
              >
                {OFFICIAL_PRESETS.map((preset) => (
                  <option key={preset.id} value={preset.id}>
                    {preset.label}
                  </option>
                ))}
                {currentSettings.presetId === 'custom' && (
                  <option value="custom">Ajuste personalizado atual</option>
                )}
              </select>
            </div>

            <div>
              <label htmlFor="batch-ambience" className="mb-1 block text-xs font-medium text-slate-200">
                Misturar com ambiente
              </label>
              <select
                id="batch-ambience"
                value={canMix ? (selectedAmbienceId ?? 'none') : 'none'}
                disabled={!canMix}
                title={canMix ? undefined : 'Escolha um preset de velocidade (Slowed, Nightcore...) para misturar'}
                onChange={(e) => {
                  const next = isAmbiencePresetId(e.target.value) ? e.target.value : null;
                  setSelectedAmbienceId(next);
                  // o segundo só continua se ainda combinar com o primeiro novo
                  if (
                    next === null ||
                    (selectedSecondAmbienceId !== null &&
                      !canCombineAmbiences(next, selectedSecondAmbienceId).ok)
                  ) {
                    setSelectedSecondAmbienceId(null);
                  }
                }}
                className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white disabled:opacity-50"
              >
                <option value="none">Nenhum</option>
                {AMBIENCE_PRESET_IDS.map((id) => (
                  <option key={id} value={id}>
                    {getPresetById(id).label}
                  </option>
                ))}
              </select>
            </div>

            <div>
              <label
                htmlFor="batch-second-ambience"
                className="mb-1 block text-xs font-medium text-slate-200"
              >
                Segundo ambiente (opcional)
              </label>
              <select
                id="batch-second-ambience"
                value={
                  canMix && selectedAmbienceId !== null ? (selectedSecondAmbienceId ?? 'none') : 'none'
                }
                disabled={!canMix || selectedAmbienceId === null}
                title={
                  canMix && selectedAmbienceId !== null
                    ? 'Até 2 ambientes, de grupos diferentes e que combinem'
                    : 'Escolha primeiro um preset de velocidade e um ambiente'
                }
                onChange={(e) =>
                  setSelectedSecondAmbienceId(
                    isAmbiencePresetId(e.target.value) ? e.target.value : null,
                  )
                }
                className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white disabled:opacity-50"
              >
                <option value="none">Nenhum</option>
                {AMBIENCE_PRESET_IDS.filter((id) => id !== selectedAmbienceId).map((id) => {
                  const check =
                    selectedAmbienceId === null
                      ? { ok: true as const }
                      : canCombineAmbiences(selectedAmbienceId, id);
                  return (
                    <option
                      key={id}
                      value={id}
                      disabled={!check.ok}
                      title={check.ok ? undefined : check.reason}
                    >
                      {getPresetById(id).label}
                      {check.ok ? '' : ' (não combina)'}
                    </option>
                  );
                })}
              </select>
            </div>

            <div>
              <label htmlFor="batch-mode" className="mb-1 block text-xs font-medium text-slate-200">
                Calibração
              </label>
              <select
                id="batch-mode"
                value={mode}
                onChange={(e) => setMode(e.target.value as JobMode)}
                className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white"
              >
                <option value="auto">Automático (ajusta ao BPM)</option>
                <option value="manual">Manual (configuração fixa)</option>
              </select>
            </div>

            <div>
              <label htmlFor="batch-format" className="mb-1 block text-xs font-medium text-slate-200">
                Formato de exportação
              </label>
              <select
                id="batch-format"
                value={outputFormat}
                onChange={(e) => setOutputFormat(e.target.value as OutputFormat)}
                className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white"
              >
                <option value="mp3">MP3 320 kbps</option>
                <option value="flac">FLAC sem perdas</option>
                <option value="wav">WAV 16-bit PCM</option>
              </select>
            </div>
          </div>

          <div className="flex flex-wrap items-center justify-between gap-4 md:col-span-2">
            <div className="flex flex-wrap gap-4">
              <label className="inline-flex cursor-pointer items-center gap-2 text-xs text-slate-200">
                <input
                  type="checkbox"
                  checked={recursive}
                  onChange={(e) => setRecursive(e.target.checked)}
                  className="h-4 w-4 rounded border-slate-600 bg-studio-bg"
                />
                <span>Incluir subpastas</span>
              </label>

              <label className="inline-flex cursor-pointer items-center gap-2 text-xs text-slate-200">
                <input
                  type="checkbox"
                  checked={preserveMetadata}
                  onChange={(e) => setPreserveMetadata(e.target.checked)}
                  className="h-4 w-4 rounded border-slate-600 bg-studio-bg"
                />
                <span>Preservar tags e capa do álbum</span>
              </label>
            </div>

            <div className="flex flex-wrap gap-2">
              <button
                type="submit"
                disabled={scanning || !sourceDir.trim()}
                className="inline-flex items-center gap-2 rounded-lg border border-studio-border bg-studio-bg px-3.5 py-2 text-sm font-semibold text-slate-100 hover:border-violet-400 disabled:opacity-40"
              >
                <FolderSearch className="h-4 w-4" aria-hidden="true" />
                <span>{scanning ? 'Escaneando...' : 'Escanear pasta'}</span>
              </button>

              <button
                type="button"
                disabled={startingBatch || !sourceDir.trim() || !outputDir.trim()}
                onClick={() => void handleStartBatch()}
                className="inline-flex items-center gap-2 rounded-lg bg-violet-600 px-4 py-2 text-sm font-semibold text-white hover:bg-violet-500 disabled:opacity-40"
              >
                <Play className="h-4 w-4" aria-hidden="true" />
                <span>{startingBatch ? 'Criando fila...' : 'Iniciar lote'}</span>
              </button>
            </div>
          </div>
        </form>

        {scanResult && (
          <div className="mt-4 rounded-xl border border-studio-border bg-studio-bg/80 p-3.5">
            <p className="mb-2 text-xs font-semibold text-slate-200">
              Prévia da pasta: {scanResult.totalFiles} arquivo(s) de áudio compatível(is)
            </p>
            {scanResult.files.length === 0 ? (
              <p className="text-xs text-slate-400">
                Nenhuma música compatível encontrada nesta pasta.
              </p>
            ) : (
              <ul className="max-h-48 space-y-1.5 overflow-y-auto text-xs">
                {scanResult.files.map((item) => (
                  <li
                    key={item.sourcePath}
                    className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-studio-border/60 bg-studio-card/60 px-2.5 py-1.5"
                  >
                    <div className="min-w-0">
                      <span className="font-medium text-white">
                        {item.metadata.title || item.filename}
                      </span>
                      {item.metadata.artist && (
                        <span className="ml-2 text-slate-400">· {item.metadata.artist}</span>
                      )}
                    </div>
                    <div className="flex items-center gap-2 text-slate-300">
                      {item.metadata.hasCoverArt && (
                        <span className="inline-flex items-center gap-1 rounded bg-emerald-500/15 px-1.5 py-0.5 text-[11px] text-emerald-300">
                          <ImageIcon className="h-3 w-3" aria-hidden="true" />
                          Com capa
                        </span>
                      )}
                      <span>{formatSeconds(item.durationSeconds)}</span>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>
        )}
      </section>

      {/* Monitor Ao Vivo do Lote */}
      {activeBatch && (
        <section
          aria-live="polite"
          className="rounded-xl border border-violet-500/40 bg-studio-card p-4 sm:p-5"
        >
          <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
            <div>
              <h3 className="flex items-center gap-2 text-base font-bold text-white">
                <Layers className="h-4 w-4 text-violet-400" aria-hidden="true" />
                <span>Monitor do Lote Atual</span>
                {activeBatch.isDone ? (
                  <span className="inline-flex items-center gap-1 rounded-full bg-emerald-500/20 px-2.5 py-0.5 text-xs font-medium text-emerald-200">
                    <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                    Finalizado
                  </span>
                ) : (
                  <span className="inline-flex items-center gap-1 rounded-full bg-violet-500/20 px-2.5 py-0.5 text-xs font-medium text-violet-200">
                    Em execução
                  </span>
                )}
              </h3>
              <p className="mt-1 text-xs text-slate-300">
                Total: {activeBatch.total} · Prontos: {activeBatch.completed} · Processando:{' '}
                {activeBatch.running} · Na fila: {activeBatch.pending} · Falhas:{' '}
                {activeBatch.failed} · Cancelados: {activeBatch.cancelled}
              </p>
            </div>

            {!activeBatch.isDone && (
              <button
                type="button"
                onClick={() => void onCancelBatch(activeBatch.batchId)}
                className="inline-flex items-center gap-1.5 rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-1.5 text-xs font-semibold text-rose-200 hover:bg-rose-500/20"
              >
                <Ban className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Cancelar lote</span>
              </button>
            )}
          </div>

          <div className="mb-4">
            <div className="mb-1 flex justify-between text-xs text-slate-300">
              <span>Progresso geral</span>
              <span className="font-mono font-semibold">{activeBatch.overallProgress}%</span>
            </div>
            <div className="h-2.5 w-full overflow-hidden rounded-full bg-studio-bg">
              <div
                style={{ width: `${activeBatch.overallProgress}%` }}
                className="h-full bg-gradient-to-r from-violet-500 to-cyan-400 transition-all"
              />
            </div>
          </div>

          <ul className="space-y-2">
            {activeBatch.jobs.map((job) => (
              <li
                key={job.id}
                className="rounded-lg border border-studio-border bg-studio-bg/80 p-3 text-xs"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="font-medium text-white">
                    {basenameFromPath(job.outputPath) || `Job ${job.id.slice(0, 8)}`}
                  </span>
                  <div className="flex items-center gap-2">
                    <span className="rounded bg-slate-800 px-2 py-0.5 font-medium text-slate-200">
                      {STATUS_LABELS_PT[job.status]} · {job.progress}%
                    </span>
                    {job.status === 'completed' && (
                      <a
                        href={getJobAudioUrl(job.id, true)}
                        download
                        className="inline-flex items-center gap-1 rounded bg-emerald-500/20 px-2 py-1 font-semibold text-emerald-200 hover:bg-emerald-500/30"
                      >
                        <Download className="h-3 w-3" aria-hidden="true" />
                        <span>Baixar</span>
                      </a>
                    )}
                  </div>
                </div>
                {job.errorMessage && <p className="mt-1.5 text-rose-300">{job.errorMessage}</p>}
              </li>
            ))}
          </ul>
        </section>
      )}

      {/* Histórico recente da fila */}
      <section className="rounded-xl border border-studio-border bg-studio-card p-4 sm:p-5">
        <div className="mb-3 flex items-center justify-between gap-2">
          <h3 className="text-sm font-semibold text-white">
            Histórico da fila ({jobsHistory.length})
          </h3>
          <button
            type="button"
            onClick={() => void onRefreshJobs()}
            className="inline-flex items-center gap-1.5 rounded-lg border border-studio-border bg-studio-bg px-2.5 py-1 text-xs font-medium text-slate-200 hover:border-slate-500"
          >
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Atualizar</span>
          </button>
        </div>

        {jobsHistory.length === 0 ? (
          <p className="text-xs text-slate-400">Nenhum job registrado no banco local ainda.</p>
        ) : (
          <ul className="space-y-2">
            {jobsHistory.slice(0, 12).map((job) => (
              <li
                key={job.id}
                className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-studio-border bg-studio-bg/70 px-3 py-2 text-xs"
              >
                <div className="min-w-0">
                  <p className="truncate font-medium text-white">
                    {basenameFromPath(job.outputPath) || `Faixa ${job.trackId.slice(0, 8)}`}
                  </p>
                  <p className="text-slate-400">
                    Preset: {job.presetId} · Formato: {job.outputFormat.toUpperCase()} ·{' '}
                    {STATUS_LABELS_PT[job.status]} ({job.progress}%)
                  </p>
                </div>

                <div className="flex items-center gap-2">
                  {(job.status === 'pending' || job.status === 'running') && (
                    <button
                      type="button"
                      onClick={() => void onCancelSingleJob(job.id)}
                      className="rounded border border-rose-500/40 bg-rose-500/10 px-2.5 py-1 font-medium text-rose-200 hover:bg-rose-500/20"
                    >
                      Cancelar
                    </button>
                  )}
                  {job.status === 'completed' && (
                    <a
                      href={getJobAudioUrl(job.id, true)}
                      download
                      className="inline-flex items-center gap-1 rounded border border-emerald-500/40 bg-emerald-500/15 px-2.5 py-1 font-medium text-emerald-200 hover:bg-emerald-500/25"
                    >
                      <Download className="h-3.5 w-3.5" aria-hidden="true" />
                      <span>Baixar</span>
                    </a>
                  )}
                </div>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  );
}
