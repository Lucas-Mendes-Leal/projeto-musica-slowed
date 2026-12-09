import {
  clampAudioSettings,
  combinePresets,
  computeAutoSettings,
  getPresetById,
  customBaseSettings,
  getCustomSelectedAmbiences,
  getSelectedAmbiences,
  isSpeedCustomPreset,
  stripAmbienceTags,
  toggleCustomAmbience,
  isSpeedPresetId,
  mixAmbienceIntoSettings,
  toggleAmbienceSelection,
  type AmbiencePresetId,
  type AudioSettings,
  type AutoBpmRecommendation,
  type CustomPreset,
  type CustomPresetFamily,
  type PresetExportEnvelope,
  type PresetId,
} from '@slowcore/audio-presets';
import { useCallback, useEffect, useState } from 'react';
import { studioClient } from './api/studioClient.js';
import { BatchQueuePanel } from './components/BatchQueuePanel.js';
import { HeaderBar } from './components/HeaderBar.js';
import { PresetsManagerPanel } from './components/PresetsManagerPanel.js';
import { ProducerModePanel } from './components/ProducerModePanel.js';
import { StudioWorkspace } from './components/StudioWorkspace.js';
import { VideoExporterPanel } from './components/VideoExporterPanel.js';
import type {
  BatchScanResponse,
  BatchStatusResponse,
  DspCapabilities,
  GpuCapabilities,
  HealthResponse,
  JobItem,
  JobMode,
  OutputFormat,
  StemSeparation,
  StudioTabId,
  StylePresetInfo,
  TrackItem,
  TrackWaveform,
} from './types/studio.js';

export function App() {
  const [activeTab, setActiveTab] = useState<StudioTabId>('studio');
  const [health, setHealth] = useState<HealthResponse | null>(null);
  const [capabilities, setCapabilities] = useState<DspCapabilities | null>(null);
  const [connectionError, setConnectionError] = useState<string | null>(null);
  const [bannerError, setBannerError] = useState<string | null>(null);

  const [tracks, setTracks] = useState<TrackItem[]>([]);
  const [selectedTrackId, setSelectedTrackId] = useState<string | null>(null);
  const [uploadingTrack, setUploadingTrack] = useState(false);

  const [waveform, setWaveform] = useState<TrackWaveform | null>(null);
  const [waveformLoading, setWaveformLoading] = useState(false);

  const [bpmByTrack, setBpmByTrack] = useState<Record<string, number | null>>({});
  const [mode, setMode] = useState<JobMode>('auto');
  const [settings, setSettings] = useState<AudioSettings>(() => getPresetById('slowed-reverb').settings);
  const [autoRecommendation, setAutoRecommendation] = useState<AutoBpmRecommendation | null>(() =>
    computeAutoSettings('slowed-reverb', null),
  );
  const [outputFormat, setOutputFormat] = useState<OutputFormat>('mp3');

  const [jobs, setJobs] = useState<JobItem[]>([]);
  const [renderingJob, setRenderingJob] = useState(false);
  const [customPresets, setCustomPresets] = useState<CustomPreset[]>([]);
  const [activeCustomPresetId, setActiveCustomPresetId] = useState<string | null>(null);
  const [editingCustomPresetId, setEditingCustomPresetId] = useState<string | null>(null);
  const [manualOpen, setManualOpen] = useState(false);

  const [scanResult, setScanResult] = useState<BatchScanResponse | null>(null);
  const [scanningBatch, setScanningBatch] = useState(false);
  const [startingBatch, setStartingBatch] = useState(false);
  const [activeBatch, setActiveBatch] = useState<BatchStatusResponse | null>(null);

  const [gpuCapabilities, setGpuCapabilities] = useState<GpuCapabilities | null>(null);
  const [producerStyles, setProducerStyles] = useState<StylePresetInfo[]>([]);
  const [separations, setSeparations] = useState<StemSeparation[]>([]);

  const selectedTrack = tracks.find((t) => t.id === selectedTrackId) ?? null;
  const activeBpm = selectedTrack
    ? bpmByTrack[selectedTrack.id] ?? selectedTrack.detectedBpm
    : null;

  const refreshJobs = useCallback(async () => {
    const list = await studioClient.listJobs();
    setJobs(list);
  }, []);

  const refreshTracks = useCallback(async () => {
    const list = await studioClient.listTracks();
    setTracks(list);
    setSelectedTrackId((prev) => (prev && list.some((t) => t.id === prev) ? prev : list[0]?.id ?? null));
  }, []);

  const refreshCustomPresets = useCallback(async () => {
    const list = await studioClient.listCustomPresets();
    setCustomPresets(list);
  }, []);

  const refreshProducerCapabilities = useCallback(async (probeAcestep = false) => {
    const caps = await studioClient.getProducerCapabilities(probeAcestep);
    setGpuCapabilities(caps);
  }, []);

  useEffect(() => {
    let active = true;
    async function bootstrap() {
      try {
        const [
          healthData,
          capsData,
          trackList,
          presetList,
          jobList,
          gpuCaps,
          styleList,
          sepList,
        ] = await Promise.all([
          studioClient.getHealth(),
          studioClient.getCapabilities(),
          studioClient.listTracks(),
          studioClient.listCustomPresets(),
          studioClient.listJobs(),
          studioClient.getProducerCapabilities().catch(() => null),
          studioClient.listProducerStyles().catch(() => [] as StylePresetInfo[]),
          studioClient.listSeparations().catch(() => [] as StemSeparation[]),
        ]);
        if (!active) return;
        setHealth(healthData);
        setCapabilities(capsData);
        setTracks(trackList);
        setSelectedTrackId(trackList[0]?.id ?? null);
        setCustomPresets(presetList);
        setJobs(jobList);
        setGpuCapabilities(gpuCaps);
        setProducerStyles(styleList);
        setSeparations(sepList);
        setConnectionError(null);
      } catch (err) {
        if (!active) return;
        setConnectionError(err instanceof Error ? err.message : 'Servidor local indisponível.');
      }
    }
    void bootstrap();
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    if (!selectedTrackId) {
      setWaveform(null);
      return;
    }
    let active = true;
    setWaveformLoading(true);
    void studioClient
      .getTrackWaveform(selectedTrackId, 120)
      .then((wf) => {
        if (active) setWaveform(wf);
      })
      .catch(() => {
        if (active) setWaveform(null);
      })
      .finally(() => {
        if (active) setWaveformLoading(false);
      });
    return () => {
      active = false;
    };
  }, [selectedTrackId]);

  const recalcAutoPreset = useCallback(
    async (presetId: PresetId, bpm: number | null, ambiences: readonly AmbiencePresetId[] = []) => {
      let rec: AutoBpmRecommendation;
      try {
        rec = await studioClient.previewAutoSettings(presetId, bpm);
      } catch {
        rec = computeAutoSettings(presetId, bpm);
      }
      // Fases 6 e 7: a velocidade vem do BPM e os ambientes escolhidos continuam juntos
      const [first, second] = ambiences;
      if (first !== undefined && isSpeedPresetId(rec.settings.presetId)) {
        rec = {
          ...rec,
          settings: mixAmbienceIntoSettings(rec.settings, first, second ?? null),
        };
      }
      setAutoRecommendation(rec);
      setSettings(rec.settings);
    },
    [],
  );

  /** Ambientes atuais (até 2), mantidos ao trocar de preset de velocidade (igual à extensão). */
  const currentAmbiences: AmbiencePresetId[] = getSelectedAmbiences(settings);

  // Etapa 7.7: personalizado salvo de Slowed/Nightcore ativo (e intacto) recebe ambiente
  const activeSavedForMix =
    mode === 'manual' && settings.presetId === 'custom' && activeCustomPresetId !== null
      ? customPresets.find((p) => p.id === activeCustomPresetId) ?? null
      : null;
  const customMixBase =
    activeSavedForMix &&
    isSpeedCustomPreset(activeSavedForMix) &&
    getCustomSelectedAmbiences(settings, activeSavedForMix.settings) !== null
      ? activeSavedForMix.settings
      : null;

  function handleSelectPreset(presetId: PresetId) {
    setActiveCustomPresetId(null);
    setEditingCustomPresetId(null);
    const keep = isSpeedPresetId(presetId) ? currentAmbiences : [];
    if (mode === 'auto') {
      void recalcAutoPreset(presetId, activeBpm, keep);
    } else if (keep.length > 0 && isSpeedPresetId(presetId)) {
      setSettings(combinePresets(presetId, keep[0] ?? null, keep[1] ?? null));
    } else {
      setSettings(getPresetById(presetId).settings);
    }
  }

  function handleSelectAmbience(ambienceId: AmbiencePresetId | null) {
    if (settings.presetId === 'custom' && customMixBase !== null) {
      // Etapa 7.7: Nenhum volta exatamente ao personalizado; o id ativo continua o mesmo
      const next = toggleCustomAmbience(settings, customMixBase, ambienceId);
      if (next !== null) setSettings(next);
      return;
    }
    if (!isSpeedPresetId(settings.presetId)) return;
    const speedId = settings.presetId;
    // Fase 7: toque liga/desliga (até 2); mesmo grupo troca; chip bloqueado não muda nada
    let next: AmbiencePresetId[] = [];
    if (ambienceId !== null) {
      const result = toggleAmbienceSelection(currentAmbiences, ambienceId);
      if (!result.ok) return;
      next = result.ids;
    }
    if (mode === 'auto') {
      void recalcAutoPreset(speedId, activeBpm, next);
    } else {
      setSettings(combinePresets(speedId, next[0] ?? null, next[1] ?? null));
    }
  }

  function handleSelectCustomMode() {
    setActiveCustomPresetId(null);
    setEditingCustomPresetId(null);
    setMode('manual');
    setManualOpen(true);
    setSettings((prev) =>
      clampAudioSettings({
        ...prev,
        presetId: 'custom',
        enabled: true,
      }),
    );
  }

  function handleChangeMode(nextMode: JobMode) {
    setMode(nextMode);
    if (nextMode === 'auto') {
      setActiveCustomPresetId(null);
      setEditingCustomPresetId(null);
      const targetPresetId = settings.presetId === 'custom' ? 'slowed-reverb' : settings.presetId;
      void recalcAutoPreset(targetPresetId, activeBpm, currentAmbiences);
    }
  }

  function handleAdjustBpmFactor(factor: 0.5 | 2) {
    if (!selectedTrack || !activeBpm) return;
    const adjusted = Math.round(activeBpm * factor);
    const bounded = Math.min(240, Math.max(40, adjusted));
    setBpmByTrack((prev) => ({ ...prev, [selectedTrack.id]: bounded }));
    if (mode === 'auto') {
      const targetPresetId = settings.presetId === 'custom' ? 'slowed-reverb' : settings.presetId;
      void recalcAutoPreset(targetPresetId, bounded, currentAmbiences);
    }
  }

  function handleUpdateManualSettings(patch: Partial<AudioSettings>) {
    setMode('manual');
    if (!editingCustomPresetId) {
      setActiveCustomPresetId(null);
    }
    setSettings((prev) =>
      clampAudioSettings({
        ...prev,
        ...patch,
        presetId: 'custom',
        enabled: true,
      }),
    );
  }

  async function handleUploadFile(file: File) {
    setUploadingTrack(true);
    setBannerError(null);
    try {
      const uploaded = await studioClient.uploadTrackFile(file);
      setTracks((prev) => [uploaded, ...prev.filter((t) => t.id !== uploaded.id)]);
      setSelectedTrackId(uploaded.id);
      if (mode === 'auto') {
        void recalcAutoPreset(settings.presetId, uploaded.detectedBpm, currentAmbiences);
      }
    } catch (err) {
      setBannerError(err instanceof Error ? err.message : 'Falha ao enviar música.');
    } finally {
      setUploadingTrack(false);
    }
  }

  async function handleDeleteTrack(trackId: string) {
    setBannerError(null);
    try {
      await studioClient.deleteTrack(trackId);
      setTracks((prev) => {
        const next = prev.filter((t) => t.id !== trackId);
        if (selectedTrackId === trackId) {
          setSelectedTrackId(next[0]?.id ?? null);
        }
        return next;
      });
      await refreshJobs();
    } catch (err) {
      setBannerError(err instanceof Error ? err.message : 'Não foi possível excluir a faixa.');
    }
  }

  async function handleStartRenderJob() {
    if (!selectedTrack) return;
    setRenderingJob(true);
    setBannerError(null);
    try {
      const created = await studioClient.createJob({
        trackId: selectedTrack.id,
        mode,
        presetId: settings.presetId,
        settings,
        outputFormat,
      });
      const queued = await studioClient.runJob(created.id);
      setJobs((prev) => [queued, ...prev.filter((j) => j.id !== queued.id)]);
    } catch (err) {
      setBannerError(err instanceof Error ? err.message : 'Falha ao iniciar exportação.');
    } finally {
      setRenderingJob(false);
    }
  }

  // Polling leve para jobs individuais ativos e monitor de lote em execução.
  const hasRunningJobs = jobs.some((j) => j.status === 'pending' || j.status === 'running');
  useEffect(() => {
    if (!hasRunningJobs && (!activeBatch || activeBatch.isDone)) {
      return;
    }
    const timer = window.setInterval(() => {
      if (hasRunningJobs) {
        void refreshJobs();
      }
      if (activeBatch && !activeBatch.isDone) {
        void studioClient.getBatchStatus(activeBatch.batchId).then((nextStatus) => {
          setActiveBatch(nextStatus);
          if (nextStatus.isDone) {
            void Promise.all([refreshJobs(), refreshTracks()]);
          }
        });
      }
    }, 800);
    return () => window.clearInterval(timer);
  }, [hasRunningJobs, activeBatch, refreshJobs, refreshTracks]);

  async function handleScanFolder(sourceDir: string, recursive: boolean) {
    setScanningBatch(true);
    setBannerError(null);
    try {
      const result = await studioClient.scanBatchFolder(sourceDir, recursive);
      setScanResult(result);
      return result;
    } catch (err) {
      setBannerError(err instanceof Error ? err.message : 'Erro ao escanear pasta.');
      throw err;
    } finally {
      setScanningBatch(false);
    }
  }

  async function handleStartBatch(payload: {
    sourceDir: string;
    outputDir: string;
    recursive: boolean;
    mode: JobMode;
    settings: AudioSettings;
    outputFormat: OutputFormat;
    preserveMetadata: boolean;
  }) {
    setStartingBatch(true);
    setBannerError(null);
    try {
      const created = await studioClient.createBatchJobs({
        ...payload,
        startImmediately: true,
      });
      setActiveBatch(created);
      await Promise.all([refreshJobs(), refreshTracks()]);
    } catch (err) {
      setBannerError(err instanceof Error ? err.message : 'Erro ao iniciar lote.');
    } finally {
      setStartingBatch(false);
    }
  }

  async function handleCancelBatch(batchId: string) {
    setBannerError(null);
    try {
      const updated = await studioClient.cancelBatch(batchId);
      setActiveBatch(updated);
      await refreshJobs();
    } catch (err) {
      setBannerError(err instanceof Error ? err.message : 'Não foi possível cancelar o lote.');
    }
  }

  async function handleCancelSingleJob(jobId: string) {
    setBannerError(null);
    try {
      await studioClient.cancelJob(jobId);
      await refreshJobs();
    } catch (err) {
      setBannerError(err instanceof Error ? err.message : 'Erro ao cancelar job.');
    }
  }

  async function handleSaveCustomPreset(name: string, family: CustomPresetFamily) {
    // Etapa 7.7: o salvo guarda o som, sem a marca de mistura
    const nextSettings = clampAudioSettings(
      stripAmbienceTags({ ...settings, presetId: 'custom', enabled: true }),
    );
    const saved = await studioClient.createCustomPreset({
      name,
      family,
      settings: nextSettings,
    });
    setCustomPresets((prev) => [saved, ...prev]);
    setMode('manual');
    setSettings(nextSettings);
    setActiveCustomPresetId(saved.id);
    setEditingCustomPresetId(null);
  }

  async function handleUpdateCustomPreset(
    presetId: string,
    name: string,
    family: CustomPresetFamily,
  ) {
    const nextSettings = clampAudioSettings(
      stripAmbienceTags({ ...settings, presetId: 'custom', enabled: true }),
    );
    const updated = await studioClient.updateCustomPreset(presetId, {
      name,
      family,
      settings: nextSettings,
    });
    setCustomPresets((prev) => prev.map((item) => (item.id === presetId ? updated : item)));
    setMode('manual');
    setSettings(nextSettings);
    setActiveCustomPresetId(updated.id);
    setEditingCustomPresetId(null);
  }

  function handleApplyCustomPreset(preset: CustomPreset, switchToStudio = false) {
    setEditingCustomPresetId(null);
    setMode('manual');
    setActiveCustomPresetId(preset.id);
    setSettings(customBaseSettings(preset.settings));
    if (switchToStudio) {
      setActiveTab('studio');
    }
  }

  function handleStartEditCustomPreset(preset: CustomPreset) {
    setMode('manual');
    setActiveCustomPresetId(preset.id);
    setEditingCustomPresetId(preset.id);
    setSettings(clampAudioSettings({ ...preset.settings, presetId: 'custom', enabled: true }));
    setManualOpen(true);
    setActiveTab('studio');
  }

  async function handleDeleteCustomPreset(presetId: string) {
    await studioClient.deleteCustomPreset(presetId);
    setCustomPresets((prev) => prev.filter((p) => p.id !== presetId));
    if (activeCustomPresetId === presetId) {
      setActiveCustomPresetId(null);
    }
    if (editingCustomPresetId === presetId) {
      setEditingCustomPresetId(null);
    }
  }

  async function handleImportEnvelope(envelope: PresetExportEnvelope) {
    const summary = await studioClient.importPresetsEnvelope(envelope);
    await refreshCustomPresets();
    return summary;
  }

  const activeCustomPreset =
    mode === 'manual' &&
    settings.enabled &&
    settings.presetId === 'custom' &&
    activeCustomPresetId !== null
      ? customPresets.find((p) => p.id === activeCustomPresetId) ?? null
      : null;

  const editingCustomPreset =
    editingCustomPresetId !== null
      ? customPresets.find((p) => p.id === editingCustomPresetId) ?? null
      : null;

  const latestTrackJob =
    selectedTrackId ? jobs.find((j) => j.trackId === selectedTrackId) ?? null : null;
  const activeJobsCount = jobs.filter(
    (j) => j.status === 'pending' || j.status === 'running',
  ).length;

  return (
    <div className="min-h-screen overflow-x-hidden bg-studio-bg text-slate-100">
      <HeaderBar
        activeTab={activeTab}
        onSelectTab={setActiveTab}
        health={health}
        capabilities={capabilities}
        gpuCapabilities={gpuCapabilities}
        connectionError={connectionError}
        activeJobsCount={activeJobsCount}
        customPresetsCount={customPresets.length}
      />

      <main className="mx-auto max-w-7xl px-4 py-6 sm:px-6">
        {bannerError && (
          <div
            role="alert"
            className="mb-5 flex flex-wrap items-center justify-between gap-2 rounded-xl border border-rose-500/40 bg-rose-500/10 px-4 py-3 text-sm text-rose-200"
          >
            <span>{bannerError}</span>
            <button
              type="button"
              onClick={() => setBannerError(null)}
              className="rounded px-2 py-0.5 text-xs font-semibold hover:bg-rose-500/20"
            >
              Fechar
            </button>
          </div>
        )}

        {activeTab === 'studio' && (
          <StudioWorkspace
            tracks={tracks}
            selectedTrackId={selectedTrackId}
            onSelectTrack={(id) => setSelectedTrackId(id)}
            onUploadFile={handleUploadFile}
            uploadingTrack={uploadingTrack}
            onDeleteTrack={handleDeleteTrack}
            waveform={waveform}
            waveformLoading={waveformLoading}
            activeBpm={activeBpm}
            onAdjustBpmFactor={handleAdjustBpmFactor}
            mode={mode}
            onChangeMode={handleChangeMode}
            settings={settings}
            onSelectPreset={handleSelectPreset}
            onSelectAmbience={handleSelectAmbience}
            customMixBase={customMixBase}
            onSelectCustomMode={handleSelectCustomMode}
            onUpdateManualSettings={handleUpdateManualSettings}
            autoRecommendation={autoRecommendation}
            customPresets={customPresets}
            activeCustomPresetId={activeCustomPreset?.id ?? null}
            editingCustomPreset={editingCustomPreset}
            manualOpen={manualOpen}
            onManualOpenChange={setManualOpen}
            onApplyCustomPreset={(preset) => handleApplyCustomPreset(preset, false)}
            onStartEditCustomPreset={handleStartEditCustomPreset}
            onCancelEditCustomPreset={() => setEditingCustomPresetId(null)}
            onSaveCustomPreset={handleSaveCustomPreset}
            onUpdateCustomPreset={handleUpdateCustomPreset}
            outputFormat={outputFormat}
            onChangeOutputFormat={setOutputFormat}
            onStartRenderJob={handleStartRenderJob}
            renderingJob={renderingJob}
            latestTrackJob={latestTrackJob}
            getTrackAudioUrl={(id) => studioClient.getTrackAudioUrl(id)}
            getJobAudioUrl={(id, download) => studioClient.getJobAudioUrl(id, download)}
          />
        )}

        {activeTab === 'producer' && (
          <ProducerModePanel
            tracks={tracks}
            selectedTrackId={selectedTrackId}
            gpuCapabilities={gpuCapabilities}
            styles={producerStyles}
            separations={separations}
            onRefreshCapabilities={refreshProducerCapabilities}
            onSeparated={(created) =>
              setSeparations((prev) => [
                created,
                ...prev.filter((item) => item.separationId !== created.separationId),
              ])
            }
            onRefreshJobs={refreshJobs}
          />
        )}

        {activeTab === 'batch' && (
          <BatchQueuePanel
            currentSettings={settings}
            onScanFolder={handleScanFolder}
            scanResult={scanResult}
            scanning={scanningBatch}
            onStartBatch={handleStartBatch}
            startingBatch={startingBatch}
            activeBatch={activeBatch}
            onCancelBatch={handleCancelBatch}
            jobsHistory={jobs}
            onCancelSingleJob={handleCancelSingleJob}
            onRefreshJobs={refreshJobs}
            getJobAudioUrl={(id, download) => studioClient.getJobAudioUrl(id, download)}
          />
        )}

        {activeTab === 'video' && (
          <VideoExporterPanel
            tracks={tracks}
            jobs={jobs}
            selectedTrackId={selectedTrackId}
            currentSettings={settings}
            onRefreshJobs={refreshJobs}
          />
        )}

        {activeTab === 'presets' && (
          <PresetsManagerPanel
            currentSettings={settings}
            customPresets={customPresets}
            activeCustomPresetId={activeCustomPreset?.id ?? null}
            onSaveCurrentPreset={handleSaveCustomPreset}
            onApplyCustomPreset={(preset) => handleApplyCustomPreset(preset, true)}
            onStartEditCustomPreset={handleStartEditCustomPreset}
            onDeleteCustomPreset={handleDeleteCustomPreset}
            onImportEnvelope={handleImportEnvelope}
            onExportEnvelope={() => studioClient.exportPresetsEnvelope()}
          />
        )}
      </main>
    </div>
  );
}
