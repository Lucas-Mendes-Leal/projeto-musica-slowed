export type AndroidTabName = 'local' | 'youtube' | 'youtube-music' | 'web';

export interface PersonalPlaylistTrack {
  readonly id: string;
  readonly title: string;
  readonly author: string;
  readonly durationSeconds: number;
  readonly sourceUrl: string;
  readonly videoId: string;
  readonly fileName: string;
  readonly mimeType: string;
  readonly sizeBytes: number;
  readonly addedAtMs: number;
  readonly audioUrl: string;
  readonly thumbnailUrl: string;
  readonly audioBitrateKbps: number;
}

export type YoutubeDownloadStage =
  | 'IDLE'
  | 'INITIALIZING'
  | 'EXTRACTING'
  | 'DOWNLOADING'
  | 'CONVERTING'
  | 'UPDATING_ENGINE'
  | 'DONE'
  | 'CANCELLED'
  | 'ERROR';

export interface YoutubeDownloadStatus {
  readonly stage: YoutubeDownloadStage;
  readonly progressPercent: number;
  readonly etaSeconds: number;
  readonly message: string;
  readonly sourceUrl: string;
  readonly trackId: string | null;
  readonly errorMessage: string | null;
  readonly busy: boolean;
}

export interface YouTubeAccountStatus {
  readonly loggedIn: boolean;
  readonly useAccount: boolean;
}

export interface SlowCoreAndroidMediaControl {
  play(): boolean;
  pause(): boolean;
  toggle(): boolean;
  stop(): boolean;
  /** Fase 10: botão Repetir da notificação (liga "Repetir música" ou desliga a repetição). */
  toggleRepeat?(): boolean;
  /** Etapa 10.8: barrinha de tempo, próxima e anterior da notificação. */
  seekTo?(seconds: number): boolean;
  next?(): boolean;
  previous?(): boolean;
  /** Fase 11: troca o efeito (preset oficial) e mistura/desmarca ambiente pela Bolha. */
  setPreset?(id: string): boolean;
  toggleAmbience?(id: string): boolean;
}

export interface SlowCoreAndroidBridge {
  saveWavFile?(base64Data: string, filename: string): boolean;
  saveJsonFile?(jsonText: string, filename: string): boolean;
  notifyPlaybackState?(isPlaying: boolean, title: string): void;
  /** Fase 10: avisa a notificação se há repetição ligada (música inteira ou trecho). */
  notifyRepeatState?(on: boolean): void;
  /** Etapa 10.8: posição, duração, velocidade e capa em JSON (ver playbackDetails.ts). */
  notifyPlaybackDetails?(json: string): void;
  /** Fase 11: estado atual do efeito em JSON para a Bolha (ver effectState.ts). */
  notifyEffectState?(json: string): void;
  switchTab?(tab: AndroidTabName): void;
  /** Lista de presets salvos compartilhada entre as abas do app (JSON de array ou ""). */
  loadCustomPresetsJson?(): string;
  /** Grava a lista compartilhada. O app so aceita gravacao vinda do Arquivo Local. */
  saveCustomPresetsJson?(json: string): boolean;
  /** Abre a Bolha Flutuante (pede a permissao de sobreposicao so neste momento). */
  openFloatingBubble?(): boolean;
  /** Opcoes avancadas da Bolha (mix global e deteccao via ADB/Shizuku). */
  openFloatingBubbleOptions?(): boolean;
  isFloatingBubbleRunning?(): boolean;
  isFloatingBubbleAutoShowEnabled?(): boolean;
  setFloatingBubbleAutoShow?(enabled: boolean): boolean;
  /** Etapa 6.5: loop de chuva (rain-calm.ogg / rain-storm.ogg) em base64, ou "". */
  readTextureBase64?(fileName: string): string;
  /**
   * Pedido da Bolha (Etapa 5C.1) em JSON; "" quando não há. O app só entrega à página do
   * endereço pedido (por isso recebe o endereço atual) e uma única vez.
   */
  consumePendingHandoff?(pageUrl: string): string;
  /** Lista de faixas salvas na Minha Playlist offline (JSON array). */
  getPersonalPlaylistJson?(): string;
  /** Estado atual do downloader do YouTube (JSON object). */
  getYoutubeDownloadStatusJson?(): string;
  /** Inicia download do audio de um video do YouTube para Minha Playlist. */
  startYoutubeAudioDownload?(url: StringOrEmpty, preferredTitle: string): boolean;
  cancelYoutubeAudioDownload?(): boolean;
  removePersonalPlaylistTrack?(trackId: string): boolean;
  movePersonalPlaylistTrack?(trackId: string, direction: number): boolean;
  exportPersonalPlaylistTrackToDownloads?(trackId: string): boolean;
  updateYoutubeDownloaderEngine?(): boolean;
  isYoutubeVideoInPlaylist?(url: string): boolean;
  getYouTubeAccountStatusJson?(): string;
  setUseYouTubeAccountForDownloads?(enabled: boolean): boolean;
}

type StringOrEmpty = string;

export interface AndroidBridgeGlobalScope {
  readonly SlowCoreAndroid?: SlowCoreAndroidBridge;
  __SLOWCORE_ANDROID_CONTROL__?: SlowCoreAndroidMediaControl;
  __SLOWCORE_PLAYLIST_UPDATED__?: () => void;
  __SLOWCORE_BUBBLE_UPDATED__?: () => void;
}

export function arrayBufferToBase64(buffer: ArrayBuffer): string {
  const bytes = new Uint8Array(buffer);
  if (bytes.length === 0) {
    return '';
  }

  // Blocos de 16 kB evitam estouro de pilha em arquivos WAV longos
  const chunkSize = 0x4000;
  const parts: string[] = [];
  for (let offset = 0; offset < bytes.length; offset += chunkSize) {
    const chunk = bytes.subarray(offset, offset + chunkSize);
    parts.push(String.fromCharCode(...chunk));
  }
  return btoa(parts.join(''));
}

export function getAndroidBridge(
  scope: AndroidBridgeGlobalScope = globalThis as unknown as AndroidBridgeGlobalScope,
): SlowCoreAndroidBridge | null {
  return scope.SlowCoreAndroid ?? null;
}

export function registerAndroidMediaControl(
  control: SlowCoreAndroidMediaControl,
  scope: AndroidBridgeGlobalScope = globalThis as unknown as AndroidBridgeGlobalScope,
): void {
  scope.__SLOWCORE_ANDROID_CONTROL__ = control;
}

export function unregisterAndroidMediaControl(
  control?: SlowCoreAndroidMediaControl,
  scope: AndroidBridgeGlobalScope = globalThis as unknown as AndroidBridgeGlobalScope,
): void {
  if (!control || scope.__SLOWCORE_ANDROID_CONTROL__ === control) {
    delete scope.__SLOWCORE_ANDROID_CONTROL__;
  }
}

export function saveWavWithFallback(
  wavBuffer: ArrayBuffer,
  filename: string,
  browserFallback: (buffer: ArrayBuffer, fileName: string) => void,
  bridge: SlowCoreAndroidBridge | null = getAndroidBridge(),
): 'android' | 'browser' {
  if (bridge && typeof bridge.saveWavFile === 'function') {
    const base64 = arrayBufferToBase64(wavBuffer);
    if (bridge.saveWavFile(base64, filename)) {
      return 'android';
    }
  }
  browserFallback(wavBuffer, filename);
  return 'browser';
}

export function saveJsonWithFallback(
  jsonText: string,
  filename: string,
  browserFallback: (json: string, fileName: string) => void,
  bridge: SlowCoreAndroidBridge | null = getAndroidBridge(),
): 'android' | 'browser' {
  if (bridge && typeof bridge.saveJsonFile === 'function') {
    if (bridge.saveJsonFile(jsonText, filename)) {
      return 'android';
    }
  }
  browserFallback(jsonText, filename);
  return 'browser';
}

const VALID_STAGES: ReadonlySet<YoutubeDownloadStage> = new Set([
  'IDLE',
  'INITIALIZING',
  'EXTRACTING',
  'DOWNLOADING',
  'CONVERTING',
  'UPDATING_ENGINE',
  'DONE',
  'CANCELLED',
  'ERROR',
]);

export const DEFAULT_YOUTUBE_ACCOUNT_STATUS: YouTubeAccountStatus = {
  loggedIn: false,
  useAccount: true,
};

export function parseYouTubeAccountStatusJson(
  raw: string | undefined | null,
): YouTubeAccountStatus {
  if (!raw || typeof raw !== 'string') return DEFAULT_YOUTUBE_ACCOUNT_STATUS;
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object') return DEFAULT_YOUTUBE_ACCOUNT_STATUS;
    const obj = parsed as Record<string, unknown>;
    return {
      loggedIn: Boolean(obj.loggedIn),
      useAccount: obj.useAccount === undefined ? true : Boolean(obj.useAccount),
    };
  } catch {
    return DEFAULT_YOUTUBE_ACCOUNT_STATUS;
  }
}

export const IDLE_YOUTUBE_DOWNLOAD_STATUS: YoutubeDownloadStatus = {
  stage: 'IDLE',
  progressPercent: 0,
  etaSeconds: -1,
  message: '',
  sourceUrl: '',
  trackId: null,
  errorMessage: null,
  busy: false,
};

export function parsePersonalPlaylistJson(raw: string | undefined | null): PersonalPlaylistTrack[] {
  if (!raw || typeof raw !== 'string') return [];
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    const tracks: PersonalPlaylistTrack[] = [];
    for (const item of parsed) {
      if (!item || typeof item !== 'object') continue;
      const obj = item as Record<string, unknown>;
      const id = typeof obj.id === 'string' ? obj.id : '';
      const title = typeof obj.title === 'string' ? obj.title : '';
      const audioUrl = typeof obj.audioUrl === 'string' ? obj.audioUrl : '';
      const fileName = typeof obj.fileName === 'string' ? obj.fileName : '';
      if (!id || !title || !audioUrl || !fileName) continue;
      tracks.push({
        id,
        title,
        author: typeof obj.author === 'string' ? obj.author : '',
        durationSeconds:
          typeof obj.durationSeconds === 'number' && Number.isFinite(obj.durationSeconds)
            ? Math.max(0, Math.round(obj.durationSeconds))
            : 0,
        sourceUrl: typeof obj.sourceUrl === 'string' ? obj.sourceUrl : '',
        videoId: typeof obj.videoId === 'string' ? obj.videoId : '',
        fileName,
        mimeType: typeof obj.mimeType === 'string' && obj.mimeType ? obj.mimeType : 'audio/mp4',
        sizeBytes:
          typeof obj.sizeBytes === 'number' && Number.isFinite(obj.sizeBytes)
            ? Math.max(0, obj.sizeBytes)
            : 0,
        addedAtMs:
          typeof obj.addedAtMs === 'number' && Number.isFinite(obj.addedAtMs)
            ? Math.max(0, obj.addedAtMs)
            : 0,
        audioUrl,
        thumbnailUrl: typeof obj.thumbnailUrl === 'string' ? obj.thumbnailUrl : '',
        audioBitrateKbps:
          typeof obj.audioBitrateKbps === 'number' && Number.isFinite(obj.audioBitrateKbps)
            ? Math.max(0, Math.round(obj.audioBitrateKbps))
            : 0,
      });
    }
    return tracks;
  } catch {
    return [];
  }
}

export function parseYoutubeDownloadStatusJson(
  raw: string | undefined | null,
): YoutubeDownloadStatus {
  if (!raw || typeof raw !== 'string') return IDLE_YOUTUBE_DOWNLOAD_STATUS;
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object') return IDLE_YOUTUBE_DOWNLOAD_STATUS;
    const obj = parsed as Record<string, unknown>;
    const rawStage = typeof obj.stage === 'string' ? (obj.stage as YoutubeDownloadStage) : 'IDLE';
    const stage: YoutubeDownloadStage = VALID_STAGES.has(rawStage) ? rawStage : 'IDLE';
    return {
      stage,
      progressPercent:
        typeof obj.progressPercent === 'number' && Number.isFinite(obj.progressPercent)
          ? Math.min(100, Math.max(0, Math.round(obj.progressPercent)))
          : 0,
      etaSeconds:
        typeof obj.etaSeconds === 'number' && Number.isFinite(obj.etaSeconds)
          ? Math.round(obj.etaSeconds)
          : -1,
      message: typeof obj.message === 'string' ? obj.message : '',
      sourceUrl: typeof obj.sourceUrl === 'string' ? obj.sourceUrl : '',
      trackId: typeof obj.trackId === 'string' ? obj.trackId : null,
      errorMessage: typeof obj.errorMessage === 'string' ? obj.errorMessage : null,
      busy: Boolean(obj.busy),
    };
  } catch {
    return IDLE_YOUTUBE_DOWNLOAD_STATUS;
  }
}
