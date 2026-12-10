import type {
  AudioPresetDefinition,
  AudioSettings,
  AutoBpmRecommendation,
  CustomPreset,
  PresetExportEnvelope,
  PresetId,
  ReverbRoomType,
} from '@slowcore/audio-presets';

export type StudioTabId = 'studio' | 'producer' | 'batch' | 'video' | 'presets';
export type JobMode = 'auto' | 'manual';
export type OutputFormat = 'wav' | 'flac' | 'mp3';
export type JobStatus = 'pending' | 'running' | 'completed' | 'failed' | 'cancelled';
export type WaveStyle = 'cline' | 'line' | 'p2p' | 'point';
export type CoverSourceKind = 'uploaded' | 'embedded' | 'fallback';
export type DemucsModelName = 'htdemucs' | 'htdemucs_ft' | 'htdemucs_6s';
export type StyleCategory = 'produtor' | 'acustico' | 'eletronico' | 'urbano' | 'atmosferico';
export type StyleEngine = 'acestep-1.5' | 'acestep-local' | 'stem-remix' | 'musicgen-melody';

export interface HealthResponse {
  status: 'ok';
  version: string;
  databaseReady: boolean;
  officialPresetsCount: number;
}

export interface DspCapabilities {
  ffmpegAvailable: boolean;
  ffprobeAvailable: boolean;
  rubberbandAvailable: boolean;
  supportedFormats: string[];
  targetLufsDefault: number;
}

export interface TrackItem {
  id: string;
  title: string;
  artist: string | null;
  album: string | null;
  hasCoverArt: boolean;
  originalFilename: string;
  sourcePath: string;
  durationSeconds: number | null;
  sampleRate: number | null;
  channels: number | null;
  detectedBpm: number | null;
  createdAt: string;
  updatedAt: string;
}

export interface TrackWaveform {
  trackId: string;
  durationSeconds: number;
  sampleRate: number;
  channels: number;
  bars: number[];
}

export interface JobItem {
  id: string;
  trackId: string;
  batchId: string | null;
  status: JobStatus;
  mode: JobMode;
  presetId: PresetId;
  settings: AudioSettings;
  outputFormat: OutputFormat | 'mp4';
  outputPath: string | null;
  progress: number;
  errorMessage: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface AudioMetadata {
  title: string | null;
  artist: string | null;
  album: string | null;
  albumArtist: string | null;
  date: string | null;
  genre: string | null;
  trackNumber: string | null;
  comment: string | null;
  hasCoverArt: boolean;
  coverMimeType: string | null;
}

export interface ScannedAudioFile {
  filename: string;
  sourcePath: string;
  extension: string;
  durationSeconds: number | null;
  sampleRate: number | null;
  channels: number | null;
  metadata: AudioMetadata;
}

export interface BatchScanResponse {
  sourceDir: string;
  recursive: boolean;
  totalFiles: number;
  files: ScannedAudioFile[];
}

export interface BatchStatusResponse {
  batchId: string;
  total: number;
  pending: number;
  running: number;
  completed: number;
  failed: number;
  cancelled: number;
  overallProgress: number;
  isDone: boolean;
  jobs: JobItem[];
}

export interface BatchCreateResponse extends BatchStatusResponse {
  sourceDir: string;
  outputDir: string;
}

export interface PresetImportResponse {
  importedCount: number;
  createdCount: number;
  updatedCount: number;
  presets: CustomPreset[];
}

export interface VideoCopyResponse {
  suggestedTitle: string;
  suggestedDescription: string;
  suggestedTags: string[];
}

export interface VisualUploadResponse {
  filename: string;
  visualPath: string;
  isGif: boolean;
  previewUrl: string;
}

export interface VideoExportResponse {
  outputPath: string;
  outputFilename: string;
  downloadUrl: string;
  previewUrl: string;
  videoJobId: string | null;
  width: number;
  height: number;
  fps: number;
  videoCodec: string;
  pixelFormat: string;
  audioCodec: string;
  audioBitrateKbps: number | null;
  durationSeconds: number;
  fileSizeBytes: number;
  usedCoverSource: CoverSourceKind;
  youtubeCopy: VideoCopyResponse;
}

export interface GpuCapabilities {
  torchAvailable: boolean;
  cudaAvailable: boolean;
  cudaVersion: string | null;
  deviceName: string | null;
  vramTotalMb: number | null;
  vramFreeMb: number | null;
  demucsAvailable: boolean;
  musicgenAvailable: boolean;
  acestepAvailable: boolean;
  acestepDiffusersAvailable?: boolean;
  acestepServerAvailable?: boolean;
  acestepModelId?: string;
  recommendedDevice: 'cuda' | 'cpu';
  supportedModels: DemucsModelName[];
}

export interface StylePresetInfo {
  id: string;
  name: string;
  category: StyleCategory;
  subtitle: string;
  description: string;
  instrumentsSummary: string;
  recommendedEngine: StyleEngine;
  defaultSpeed: number;
  defaultCoverStrength?: number;
  preservePitch?: boolean;
  subBassBoostDb?: number;
  drumPunch?: number;
  channels?: Record<string, StemChannelSettings>;
  promptTemplate: string;
  suggestedBpmHint: string;
}

export interface StemFileInfo {
  stemName: string;
  label: string;
  filename: string;
  filePath: string;
  downloadUrl: string;
  previewUrl: string;
}

export interface StemSeparation {
  separationId: string;
  trackId: string | null;
  title: string;
  artist: string | null;
  modelName: DemucsModelName;
  sampleRate: number;
  durationSeconds: number;
  deviceUsed: string;
  elapsedSeconds: number;
  peakVramMb: number | null;
  stems: StemFileInfo[];
  createdAt: string;
}

export interface StemChannelSettings {
  gainDb: number;
  mute: boolean;
  solo: boolean;
  reverbRoom: ReverbRoomType;
  reverbWet: number;
  lowPassHz: number;
  highPassHz: number;
  saturation: number;
  stereoWidth: number;
}

export interface ProducerRenderResponse {
  outputPath: string;
  outputFilename: string;
  outputFormat: OutputFormat;
  previewUrl: string;
  downloadUrl: string;
  jobId: string | null;
  durationSeconds: number;
  outputLufs: number | null;
  outputPeak: number;
  clipped: boolean;
  elapsedSeconds: number;
}

export type LofiFitLevel = 'boa' | 'media' | 'dificil' | 'instrumental';

/** Aviso de aptidão para Lo-Fi (estimativa, nunca bloqueio). */
export interface LofiFitResponse {
  level: LofiFitLevel;
  label: string;
  reasons: string[];
  vocalUpperMidShare: number | null;
  onsetsPerSecond: number | null;
  vocalLevelDb: number | null;
  analyzedSeconds: number;
}

export interface StyleTransferResponse {
  styleId: string;
  styleName: string;
  engineUsed: StyleEngine;
  promptUsed: string;
  separationId: string;
  outputPath: string;
  outputFilename: string;
  outputFormat: OutputFormat;
  previewUrl: string;
  downloadUrl: string;
  jobId: string | null;
  durationSeconds: number;
  outputLufs: number | null;
  outputPeak: number;
  clipped: boolean;
  detectedKeyscale?: string | null;
  resolvedBpm?: number | null;
  deviceUsed: string;
  elapsedSeconds: number;
  peakVramMb: number | null;
}

export type OfficialPresetItem = AudioPresetDefinition;
export type AutoBpmResult = AutoBpmRecommendation;
export type CustomPresetEnvelope = PresetExportEnvelope;
