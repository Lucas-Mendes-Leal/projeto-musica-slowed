import type {
  AudioPresetDefinition,
  AudioSettings,
  AutoBpmRecommendation,
  CustomPreset,
  PresetExportEnvelope,
  PresetId,
} from '@slowcore/audio-presets';

export type StudioTabId = 'studio' | 'batch' | 'presets';
export type JobMode = 'auto' | 'manual';
export type OutputFormat = 'wav' | 'flac' | 'mp3';
export type JobStatus = 'pending' | 'running' | 'completed' | 'failed' | 'cancelled';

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

export type OfficialPresetItem = AudioPresetDefinition;
export type AutoBpmResult = AutoBpmRecommendation;
export type CustomPresetEnvelope = PresetExportEnvelope;
