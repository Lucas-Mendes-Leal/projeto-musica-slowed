import type {
  AudioSettings,
  AutoBpmRecommendation,
  CustomPreset,
  CustomPresetFamily,
  PresetExportEnvelope,
  PresetId,
} from '@slowcore/audio-presets';
import type {
  BatchCreateResponse,
  BatchScanResponse,
  BatchStatusResponse,
  DemucsModelName,
  DspCapabilities,
  GpuCapabilities,
  HealthResponse,
  JobItem,
  JobMode,
  OutputFormat,
  PresetImportResponse,
  LofiFitResponse,
  ProducerRenderResponse,
  StemChannelSettings,
  StemSeparation,
  StyleEngine,
  StylePresetInfo,
  StyleTransferResponse,
  TrackItem,
  TrackWaveform,
  VideoCopyResponse,
  VideoExportResponse,
  VisualUploadResponse,
  WaveStyle,
} from '../types/studio.js';

async function requestJson<T>(url: string, init?: RequestInit): Promise<T> {
  const response = await fetch(url, init);
  if (!response.ok) {
    let message = `Erro na requisição (${response.status})`;
    try {
      const payload = (await response.json()) as { detail?: unknown };
      if (typeof payload.detail === 'string' && payload.detail.trim()) {
        message = payload.detail;
      }
    } catch {
      // Usa mensagem HTTP padrão caso o corpo não seja JSON.
    }
    throw new Error(message);
  }
  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

export const studioClient = {
  getHealth: () => requestJson<HealthResponse>('/api/health'),

  getCapabilities: () => requestJson<DspCapabilities>('/api/dsp/capabilities'),

  listTracks: () => requestJson<TrackItem[]>('/api/tracks'),

  uploadTrackFile: (file: File) => {
    const formData = new FormData();
    formData.append('file', file);
    return requestJson<TrackItem>('/api/tracks/upload', {
      method: 'POST',
      body: formData,
    });
  },

  deleteTrack: (trackId: string) =>
    requestJson<void>(`/api/tracks/${encodeURIComponent(trackId)}`, {
      method: 'DELETE',
    }),

  getTrackWaveform: (trackId: string, bars = 120) =>
    requestJson<TrackWaveform>(
      `/api/tracks/${encodeURIComponent(trackId)}/waveform?bars=${bars}`,
    ),

  getTrackAudioUrl: (trackId: string, download = false) =>
    `/api/tracks/${encodeURIComponent(trackId)}/audio${download ? '?download=1' : ''}`,

  previewAutoSettings: (presetId: PresetId, detectedBpm: number | null) =>
    requestJson<AutoBpmRecommendation>('/api/dsp/auto-settings', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ presetId, detectedBpm }),
    }),

  listJobs: (filters?: { status?: string; trackId?: string; batchId?: string }) => {
    const params = new URLSearchParams();
    if (filters?.status) params.set('status', filters.status);
    if (filters?.trackId) params.set('track_id', filters.trackId);
    if (filters?.batchId) params.set('batch_id', filters.batchId);
    const qs = params.toString();
    return requestJson<JobItem[]>(`/api/jobs${qs ? `?${qs}` : ''}`);
  },

  createJob: (payload: {
    trackId: string;
    mode: JobMode;
    presetId: PresetId;
    settings: AudioSettings;
    outputFormat: OutputFormat;
  }) =>
    requestJson<JobItem>('/api/jobs', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),

  runJob: (jobId: string) =>
    requestJson<JobItem>(`/api/jobs/${encodeURIComponent(jobId)}/run`, {
      method: 'POST',
    }),

  cancelJob: (jobId: string) =>
    requestJson<JobItem>(`/api/jobs/${encodeURIComponent(jobId)}/cancel`, {
      method: 'POST',
    }),

  getJobAudioUrl: (jobId: string, download = false) =>
    `/api/jobs/${encodeURIComponent(jobId)}/audio${download ? '?download=1' : ''}`,

  listCustomPresets: () => requestJson<CustomPreset[]>('/api/presets/custom'),

  createCustomPreset: (payload: {
    name: string;
    family?: CustomPresetFamily;
    settings: AudioSettings;
    id?: string;
  }) =>
    requestJson<CustomPreset>('/api/presets/custom', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),

  updateCustomPreset: (
    presetId: string,
    payload: {
      name: string;
      family?: CustomPresetFamily;
      settings: AudioSettings;
    },
  ) =>
    requestJson<CustomPreset>(`/api/presets/custom/${encodeURIComponent(presetId)}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),

  deleteCustomPreset: (presetId: string) =>
    requestJson<void>(`/api/presets/custom/${encodeURIComponent(presetId)}`, {
      method: 'DELETE',
    }),

  importPresetsEnvelope: (envelope: PresetExportEnvelope) =>
    requestJson<PresetImportResponse>('/api/presets/import', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(envelope),
    }),

  exportPresetsEnvelope: () => requestJson<PresetExportEnvelope>('/api/presets/export'),

  scanBatchFolder: (sourceDir: string, recursive: boolean) =>
    requestJson<BatchScanResponse>('/api/batch/scan', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ sourceDir, recursive }),
    }),

  createBatchJobs: (payload: {
    sourceDir: string;
    outputDir: string;
    recursive: boolean;
    mode: JobMode;
    settings: AudioSettings;
    outputFormat: OutputFormat;
    preserveMetadata: boolean;
    targetLufs?: number;
    startImmediately?: boolean;
  }) =>
    requestJson<BatchCreateResponse>('/api/batch/jobs', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),

  getBatchStatus: (batchId: string) =>
    requestJson<BatchStatusResponse>(`/api/batch/${encodeURIComponent(batchId)}`),

  cancelBatch: (batchId: string) =>
    requestJson<BatchStatusResponse>(`/api/batch/${encodeURIComponent(batchId)}/cancel`, {
      method: 'POST',
    }),

  generateVideoCopy: (payload: {
    title: string;
    artist?: string | null;
    presetId: PresetId;
    speed?: number | null;
    includeHashtags?: boolean;
    extraNote?: string | null;
  }) =>
    requestJson<VideoCopyResponse>('/api/video/metadata-copy', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),

  uploadVideoVisual: (file: File) => {
    const formData = new FormData();
    formData.append('file', file);
    return requestJson<VisualUploadResponse>('/api/video/upload-visual', {
      method: 'POST',
      body: formData,
    });
  },

  exportYoutubeVideo: (payload: {
    jobId?: string | null;
    trackId?: string | null;
    visualPath?: string | null;
    title?: string | null;
    artist?: string | null;
    presetId: PresetId;
    speed?: number | null;
    waveStyle: WaveStyle;
    waveColor: string;
    blurSigma: number;
    showWaveform: boolean;
    fps: 24 | 30 | 60;
  }) =>
    requestJson<VideoExportResponse>('/api/video/export', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),

  getProducerCapabilities: (probeAcestep = false) =>
    requestJson<GpuCapabilities>(
      probeAcestep ? '/api/producer/capabilities?probeAcestep=true' : '/api/producer/capabilities',
    ),

  listProducerStyles: () => requestJson<StylePresetInfo[]>('/api/producer/styles'),

  listSeparations: () => requestJson<StemSeparation[]>('/api/producer/separations'),

  separateTrackStems: (payload: {
    trackId: string;
    modelName: DemucsModelName;
    device?: 'auto' | 'cuda' | 'cpu';
    shifts?: number;
  }) =>
    requestJson<StemSeparation>('/api/producer/separate', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),

  mixProducerStems: (payload: {
    separationId: string;
    trackId?: string | null;
    outputFormat: OutputFormat;
    speed: number;
    preservePitch: boolean;
    pitchSemitones?: number;
    subBassBoostDb: number;
    drumPunch: number;
    channels: Record<string, StemChannelSettings>;
  }) =>
    requestJson<ProducerRenderResponse>('/api/producer/mix', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),

  getLofiFit: (separationId: string) =>
    requestJson<LofiFitResponse>('/api/producer/lofi-fit', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ separationId }),
    }),

  runStyleTransfer: (payload: {
    trackId?: string | null;
    separationId?: string | null;
    styleId: string;
    engine: StyleEngine;
    customPrompt?: string | null;
    lyrics?: string | null;
    keepOriginalVocals: boolean;
    vocalFreeGuide?: boolean;
    vocalBlend: number;
    startOffsetSeconds: number;
    maxDurationSeconds: number;
    coverStrength?: number;
    inferenceSteps?: number;
    bpm?: number | null;
    keyscale?: string | null;
    guidanceScale: number;
    outputFormat: OutputFormat;
    device?: 'auto' | 'cuda' | 'cpu';
  }) =>
    requestJson<StyleTransferResponse>('/api/producer/style-transfer', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }),
};
