import {
  isAmbiencePresetId,
  isOfficialPresetId,
  type AmbiencePresetId,
  type OfficialPresetId,
} from '@slowcore/audio-presets';

export type AndroidTabName = 'local' | 'playlists' | 'studio' | 'youtube' | 'youtube-music' | 'web' | 'online';
export type LocalStudioScreen = 'studio' | 'playlists' | 'editor';

export const FAVORITES_PLAYLIST_ID = 'favorites';
export const DEFAULT_PLAYLIST_COLOR = '#8B5CF6';
export const FAVORITES_PLAYLIST_COLOR = '#EC4899';
export const PLAYLIST_MAX_NAME_LENGTH = 60;
export const PLAYLIST_PALETTE_COLORS: readonly string[] = [
  '#8B5CF6',
  '#06B6D4',
  '#10B981',
  '#F59E0B',
  '#EC4899',
  '#3B82F6',
  '#EF4444',
  '#6366F1',
];

export interface PlaylistEffectConfig {
  readonly presetId: OfficialPresetId | 'custom';
  readonly ambiences: readonly AmbiencePresetId[];
  readonly customPresetId?: string;
}

export interface UserPlaylistCollection {
  readonly id: string;
  readonly name: string;
  readonly color: string;
  readonly coverTrackId: string;
  readonly isFavorites: boolean;
  readonly effect: PlaylistEffectConfig | null;
  readonly trackIds: readonly string[];
  readonly createdAtMs: number;
  readonly updatedAtMs: number;
}

export interface SavePlaylistPayload {
  readonly id?: string | null;
  readonly name: string;
  readonly color?: string;
  readonly coverTrackId?: string;
  readonly effect?: PlaylistEffectConfig | null;
}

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
  readonly contentHash?: string;
  readonly channelId?: string;
}

export interface ChannelReleaseItem {
  readonly videoId: string;
  readonly title: string;
  readonly channelId: string;
  readonly channelName: string;
  readonly publishedAtMs: number;
  readonly thumbnailUrl: string;
}

export interface ChannelReleasesSnapshot {
  readonly updatedAtMs: number;
  readonly refreshIntervalHours: number;
  readonly channelCount: number;
  readonly refreshing: boolean;
  readonly items: readonly ChannelReleaseItem[];
}

export interface ReleaseVideoPayload {
  readonly videoId: string;
  readonly presetId?: OfficialPresetId | null;
  readonly ambienceId?: AmbiencePresetId | null;
  readonly secondAmbienceId?: AmbiencePresetId | null;
}

export interface SaveRadioQueueTrackInput {
  readonly title: string;
  readonly artist: string;
  readonly videoId?: string;
  readonly thumbnailUrl?: string;
}

export interface SaveRadioQueuePayload {
  readonly name: string;
  readonly sourceUrl?: string;
  readonly tracks: readonly SaveRadioQueueTrackInput[];
}

export interface SavedRadioTrack {
  readonly title: string;
  readonly artist: string;
  readonly videoId: string;
  readonly thumbnailUrl: string;
  readonly alreadyDownloaded: boolean;
}

export interface SavedRadioQueue {
  readonly id: string;
  readonly name: string;
  readonly sourceUrl: string;
  readonly savedAtMs: number;
  readonly tracks: readonly SavedRadioTrack[];
}

export interface SavedRadioTrackOpenPayload {
  readonly videoId?: string | null;
  readonly title: string;
  readonly artist?: string | null;
  readonly presetId?: OfficialPresetId | null;
  readonly ambienceId?: AmbiencePresetId | null;
  readonly secondAmbienceId?: AmbiencePresetId | null;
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

export interface TrackRadioPayload {
  readonly videoId?: string | null;
  readonly title: string;
  readonly author?: string | null;
  readonly presetId?: OfficialPresetId | null;
  readonly ambienceId?: AmbiencePresetId | null;
  readonly secondAmbienceId?: AmbiencePresetId | null;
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
  /** Etapa 14.4: timer para dormir com abaixamento gradual de volume. */
  sleepStop?(fadeSeconds?: number): boolean;
  sleepCancel?(): boolean;
  /** Etapa P5.1: duck suave (0..1) durante AudioFocus transitório. */
  setDuck?(gainFactor: number): boolean;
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
  /** Fecha a Bolha Flutuante ativa no serviço nativo. */
  closeFloatingBubble?(): boolean;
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
  /** Fase 12 (Etapa 12.2): várias playlists e tela ativa dentro do localWebView. */
  getLocalScreen?(): string;
  getPlaylistsJson?(): string;
  savePlaylist?(payloadJson: string): string;
  deletePlaylist?(playlistId: string): boolean;
  setPlaylistTracks?(playlistId: string, trackIdsJson: string): boolean;
  /** Fase 12 (Etapa 12.5): abre janela nativa do app para escolher em quais playlists pôr a faixa. */
  openAddToPlaylistDialog?(trackRef: string): boolean;
  /** Fase 12 (Etapa 12.6): abre o seletor nativo de áudio do celular sem pedir permissão. */
  pickDeviceAudioFiles?(targetPlaylistId: string): boolean;
  /** Fase 13 (Etapa 13.1): abre a rádio da música no YouTube Music mantendo o efeito atual. */
  openTrackRadio?(payloadJson: string): boolean;
  /** Fase 13 (Etapa 13.2): histórico de reproduções local e seção Ouvir de novo. */
  recordTrackPlay?(trackId: string): boolean;
  getPlayHistoryJson?(): string;
  getListenAgainJson?(): string;
  clearPlayHistory?(): boolean;
  /** Fase 13 (Etapa 13.3): lançamentos de canais via RSS com cache offline no aparelho. */
  getChannelReleasesJson?(): string;
  refreshChannelReleases?(force: boolean): boolean;
  openReleaseVideo?(payloadJson: string): boolean;
  /** Fase 13 (Etapa 13.4 — Plano B): guardar fila da rádio do YT Music no aparelho. */
  saveRadioQueue?(payloadJson: string): boolean;
  getSavedRadiosJson?(): string;
  removeSavedRadio?(radioId: string): boolean;
  openSavedRadioTrack?(payloadJson: string): boolean;
  /** Fase 14 (Etapa 14.3): continuar de onde parou (somente faixas salvas no app). */
  loadPlaybackResumeJson?(): string;
  savePlaybackResumeJson?(json: string): boolean;
  clearPlaybackResume?(): boolean;
  /** Fase 14 (Etapa 14.4): timer para dormir no MediaPlaybackService. */
  getSleepTimerJson?(): string;
  startSleepTimerMinutes?(minutes: number): boolean;
  startSleepTimerEndOfTrack?(): boolean;
  cancelSleepTimer?(): boolean;
  notifyTrackEnded?(): boolean;
  /** Fase 14 (Etapa 14.5): letras sincronizadas por camadas (cache offline + busca plugável). */
  loadLyricsJson?(trackKey: string): string;
  saveLyricsJson?(trackKey: string, json: string): boolean;
  deleteLyrics?(trackKey: string): boolean;
  getLyricsSettingsJson?(): string;
  setLyricsSettingsJson?(json: string): boolean;
  requestLyricsSearch?(requestId: string, trackName: StringOrEmpty, artistName: StringOrEmpty): boolean;
  requestLyricsChainSearch?(
    requestId: string,
    trackKey: string,
    trackName: StringOrEmpty,
    artistName: StringOrEmpty,
    durationSeconds: number,
  ): boolean;
  /** Etapa 15.4.2: gerar ou sincronizar letra com a IA do Estúdio no PC (ponte na rede de casa). */
  getPcBridgeStatusJson?(): string;
  forgetPcBridge?(): boolean;
  pairPcBridge?(requestId: string, manualAddress: string, code: string): boolean;
  requestAiLyrics?(requestId: string, trackKey: string, plainLyrics: string, language: string): boolean;
  /** Etapa 15.6: abre a busca do Letras.mus.br na frente do usuário ("Usar esta letra"). */
  openLetrasLyricsPicker?(requestId: string, trackName: StringOrEmpty, artistName: StringOrEmpty): boolean;
  /** Fase 14 (Etapa 14.6): retrospectiva do mês 100% offline e exportação/compartilhamento PNG. */
  recordListeningJson?(payloadJson: string): boolean;
  getMonthlyHistoryJson?(): string;
  saveImageFile?(base64Data: string, filename: string): boolean;
  shareImageFile?(base64Data: string, filename: string, shareTitle: string): boolean;
  /** Pendência C (Etapa C2): backup e restauração local completo em JSON (travado em SOURCE_LOCAL). */
  exportBackupToDownloads?(studioPreferencesJson: string): string;
  shareBackupFile?(studioPreferencesJson: string): boolean;
  pickBackupFileForImport?(): boolean;
  inspectBackupJsonText?(rawJson: string): string;
  applyPendingBackup?(mode: 'merge' | 'replace'): string;
  clearPendingBackup?(): boolean;
}

type StringOrEmpty = string;

export interface AndroidBridgeGlobalScope {
  readonly SlowCoreAndroid?: SlowCoreAndroidBridge;
  __SLOWCORE_ANDROID_CONTROL__?: SlowCoreAndroidMediaControl;
  __SLOWCORE_PLAYLIST_UPDATED__?: () => void;
  __SLOWCORE_BUBBLE_UPDATED__?: () => void;
  __SLOWCORE_SET_LOCAL_SCREEN__?: (screen: LocalStudioScreen) => void;
  __SLOWCORE_FLUSH_RESUME__?: () => void;
  __SLOWCORE_SLEEP_TIMER_UPDATED__?: () => void;
  __SLOWCORE_LYRICS_SEARCH_RESULT__?: (requestId: string, resultJson: string) => void;
  __SLOWCORE_LETRAS_PICKED__?: (requestId: string, payloadJson: string | null) => void;
  __SLOWCORE_PC_BRIDGE_RESULT__?: (requestId: string, resultJson: string) => void;
  __SLOWCORE_AI_LYRICS_RESULT__?: (requestId: string, resultJson: string) => void;
  __SLOWCORE_BACKUP_PREVIEW__?: (previewJson: string | null) => void;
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

function base64ToUint8Array(base64: string): Uint8Array {
  const clean = base64.replace(/^data:image\/png;base64,/i, '').trim();
  const bin = atob(clean);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i += 1) {
    out[i] = bin.charCodeAt(i);
  }
  return out;
}

export function triggerBrowserPngDownload(base64Data: string, filename: string): boolean {
  try {
    const bytes = base64ToUint8Array(base64Data);
    const safeBytes = new Uint8Array(bytes.byteLength);
    safeBytes.set(bytes);
    const blob = new Blob([safeBytes.buffer], { type: 'image/png' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    link.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    return true;
  } catch {
    return false;
  }
}

export function savePngWithFallback(
  base64Data: string,
  filename: string,
  browserFallback: (base64: string, fileName: string) => boolean = triggerBrowserPngDownload,
  bridge: SlowCoreAndroidBridge | null = getAndroidBridge(),
): 'android' | 'browser' | 'error' {
  if (bridge && typeof bridge.saveImageFile === 'function') {
    if (bridge.saveImageFile(base64Data, filename)) {
      return 'android';
    }
  }
  return browserFallback(base64Data, filename) ? 'browser' : 'error';
}

export async function sharePngWithFallback(
  base64Data: string,
  filename: string,
  shareTitle: string,
  browserFallback: (base64: string, fileName: string) => boolean = triggerBrowserPngDownload,
  bridge: SlowCoreAndroidBridge | null = getAndroidBridge(),
): Promise<'android' | 'web-share' | 'browser-download' | 'error'> {
  if (bridge && typeof bridge.shareImageFile === 'function') {
    if (bridge.shareImageFile(base64Data, filename, shareTitle)) {
      return 'android';
    }
  }
  if (typeof navigator !== 'undefined' && typeof navigator.share === 'function' && typeof File === 'function') {
    try {
      const bytes = base64ToUint8Array(base64Data);
      const safeBytes = new Uint8Array(bytes.byteLength);
      safeBytes.set(bytes);
      const file = new File([safeBytes.buffer], filename, { type: 'image/png' });
      const canShare =
        typeof navigator.canShare === 'function' ? navigator.canShare({ files: [file] }) : true;
      if (canShare) {
        await navigator.share({ title: shareTitle, files: [file] });
        return 'web-share';
      }
    } catch {
      // Fallback para download
    }
  }
  return browserFallback(base64Data, filename) ? 'browser-download' : 'error';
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

function parsePersonalPlaylistTrack(item: unknown): PersonalPlaylistTrack | null {
  if (!item || typeof item !== 'object') return null;
  const obj = item as Record<string, unknown>;
  const id = typeof obj.id === 'string' ? obj.id : '';
  const title = typeof obj.title === 'string' ? obj.title : '';
  const audioUrl = typeof obj.audioUrl === 'string' ? obj.audioUrl : '';
  const fileName = typeof obj.fileName === 'string' ? obj.fileName : '';
  if (!id || !title || !audioUrl || !fileName) return null;
  return {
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
    ...(typeof obj.contentHash === 'string' && obj.contentHash
      ? { contentHash: obj.contentHash }
      : {}),
    ...(typeof obj.channelId === 'string' && obj.channelId
      ? { channelId: obj.channelId }
      : {}),
  };
}

export function parsePersonalPlaylistJson(raw: string | undefined | null): PersonalPlaylistTrack[] {
  if (!raw || typeof raw !== 'string') return [];
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    const tracks: PersonalPlaylistTrack[] = [];
    for (const item of parsed) {
      const track = parsePersonalPlaylistTrack(item);
      if (track) tracks.push(track);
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

/**
 * Texto do botão de download enquanto o app trabalha. Antes do áudio começar a chegar,
 * mostra a fase real enviada pelo app (ex.: buscando o áudio, tentando outro jeito) em vez
 * de um "Preparando download..." fixo, que dava a impressão de app travado.
 */
export function youtubeDownloadBusyLabel(status: YoutubeDownloadStatus): string {
  if (status.stage === 'CONVERTING') return 'Convertendo áudio...';
  if (status.progressPercent > 0) return `Baixando áudio (${status.progressPercent}%)...`;
  if (status.stage === 'EXTRACTING' || status.stage === 'DOWNLOADING') {
    const message = status.message.trim();
    if (message) return message;
  }
  return 'Preparando download...';
}

const HEX_COLOR_RE = /^#[0-9A-Fa-f]{6}$/;

export function parseLocalScreen(raw: string | undefined | null): LocalStudioScreen {
  if (raw === 'playlists') return 'playlists';
  if (raw === 'editor') return 'editor';
  return 'studio';
}

function parsePlaylistEffect(raw: unknown): PlaylistEffectConfig | null {
  if (!raw || typeof raw !== 'object') return null;
  const obj = raw as Record<string, unknown>;
  const presetId = typeof obj.presetId === 'string' ? obj.presetId.trim() : '';
  const ambiences: AmbiencePresetId[] = [];
  if (Array.isArray(obj.ambiences)) {
    for (const item of obj.ambiences) {
      if (typeof item !== 'string') continue;
      const clean = item.trim();
      if (isAmbiencePresetId(clean) && !ambiences.includes(clean)) {
        ambiences.push(clean);
        if (ambiences.length >= 2) break;
      }
    }
  }
  if (presetId === 'custom') {
    const customId =
      typeof obj.customPresetId === 'string' ? obj.customPresetId.trim().slice(0, 80) : '';
    if (!customId) return null;
    return { presetId: 'custom', ambiences, customPresetId: customId };
  }
  if (isOfficialPresetId(presetId)) {
    return { presetId, ambiences };
  }
  return null;
}

export function parsePlaylistsJson(
  raw: string | undefined | null,
): UserPlaylistCollection[] {
  if (!raw || typeof raw !== 'string') return [];
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    const seenIds = new Set<string>();
    const out: UserPlaylistCollection[] = [];
    for (const item of parsed) {
      if (!item || typeof item !== 'object') continue;
      const obj = item as Record<string, unknown>;
      const id = typeof obj.id === 'string' ? obj.id.trim() : '';
      if (!id || seenIds.has(id)) continue;
      const isFavorites = id === FAVORITES_PLAYLIST_ID;
      const rawName = typeof obj.name === 'string' ? obj.name : '';
      const cleanName = rawName.trim().replace(/\s+/g, ' ').slice(0, PLAYLIST_MAX_NAME_LENGTH).trim();
      const name = cleanName || (isFavorites ? 'Favoritas' : '');
      if (!name) continue;
      seenIds.add(id);

      const rawColor = typeof obj.color === 'string' ? obj.color.trim() : '';
      const fallbackColor = isFavorites ? FAVORITES_PLAYLIST_COLOR : DEFAULT_PLAYLIST_COLOR;
      const color = HEX_COLOR_RE.test(rawColor) ? rawColor.toUpperCase() : fallbackColor;

      const coverTrackId =
        typeof obj.coverTrackId === 'string' ? obj.coverTrackId.trim() : '';

      const trackIds: string[] = [];
      if (Array.isArray(obj.trackIds)) {
        for (const t of obj.trackIds) {
          if (typeof t !== 'string') continue;
          const cleanTrack = t.trim();
          if (cleanTrack && !trackIds.includes(cleanTrack)) {
            trackIds.push(cleanTrack);
          }
        }
      }

      const createdAtMs =
        typeof obj.createdAtMs === 'number' && Number.isFinite(obj.createdAtMs)
          ? Math.max(0, Math.round(obj.createdAtMs))
          : 0;
      const updatedAtMs =
        typeof obj.updatedAtMs === 'number' && Number.isFinite(obj.updatedAtMs)
          ? Math.max(0, Math.round(obj.updatedAtMs))
          : 0;

      out.push({
        id,
        name,
        color,
        coverTrackId,
        isFavorites,
        effect: parsePlaylistEffect(obj.effect),
        trackIds,
        createdAtMs,
        updatedAtMs,
      });
    }
    return out;
  } catch {
    return [];
  }
}

export interface PlayHistoryEntry {
  readonly trackId: string;
  readonly playCount: number;
  readonly lastPlayedAtMs: number;
}

export interface ListeningBucket {
  readonly dateKey: string;
  readonly monthKey: string;
  readonly trackId: string;
  readonly trackTitle: string;
  readonly trackAuthor: string;
  readonly effectId: string;
  readonly effectLabel: string;
  readonly listenedSeconds: number;
  readonly playCount: number;
  readonly updatedAtMs: number;
}

export interface MonthlyHistorySnapshot {
  readonly version: number;
  readonly startedAtMs: number;
  readonly buckets: readonly ListeningBucket[];
}

export const EMPTY_MONTHLY_HISTORY_SNAPSHOT: MonthlyHistorySnapshot = {
  version: 1,
  startedAtMs: 0,
  buckets: [],
};

const VALID_DATE_KEY_REGEX = /^\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])$/;

function isRealCalendarDateKey(dateKey: string): boolean {
  if (!VALID_DATE_KEY_REGEX.test(dateKey)) return false;
  const year = Number(dateKey.slice(0, 4));
  const month = Number(dateKey.slice(5, 7));
  const day = Number(dateKey.slice(8, 10));
  const probe = new Date(year, month - 1, day);
  return (
    probe.getFullYear() === year &&
    probe.getMonth() + 1 === month &&
    probe.getDate() === day
  );
}

export function parseMonthlyHistoryJson(raw: string | undefined | null): MonthlyHistorySnapshot {
  if (!raw || typeof raw !== 'string') return EMPTY_MONTHLY_HISTORY_SNAPSHOT;
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return EMPTY_MONTHLY_HISTORY_SNAPSHOT;
    }
    const obj = parsed as Record<string, unknown>;
    const version =
      typeof obj.version === 'number' && Number.isFinite(obj.version)
        ? Math.max(1, Math.round(obj.version))
        : 1;
    const startedAtMs =
      typeof obj.startedAtMs === 'number' && Number.isFinite(obj.startedAtMs)
        ? Math.max(0, Math.round(obj.startedAtMs))
        : 0;
    const rawBuckets = Array.isArray(obj.buckets) ? obj.buckets : [];
    const buckets: ListeningBucket[] = [];
    for (const item of rawBuckets) {
      if (!item || typeof item !== 'object' || Array.isArray(item)) continue;
      const rec = item as Record<string, unknown>;
      const dateKey = typeof rec.dateKey === 'string' ? rec.dateKey.trim() : '';
      if (!isRealCalendarDateKey(dateKey)) continue;
      const trackId = typeof rec.trackId === 'string' ? rec.trackId.trim() : '';
      if (!trackId) continue;
      const listenedSeconds =
        typeof rec.listenedSeconds === 'number' && Number.isFinite(rec.listenedSeconds)
          ? Math.max(0, Math.round(rec.listenedSeconds))
          : 0;
      const playCount =
        typeof rec.playCount === 'number' && Number.isFinite(rec.playCount)
          ? Math.max(0, Math.round(rec.playCount))
          : 0;
      if (listenedSeconds <= 0 && playCount <= 0) continue;
      const trackTitle = typeof rec.trackTitle === 'string' ? rec.trackTitle.trim() : '';
      const trackAuthor = typeof rec.trackAuthor === 'string' ? rec.trackAuthor.trim() : '';
      const effectId =
        typeof rec.effectId === 'string' && rec.effectId.trim()
          ? rec.effectId.trim()
          : 'original';
      const effectLabel =
        typeof rec.effectLabel === 'string' && rec.effectLabel.trim()
          ? rec.effectLabel.trim()
          : 'Original (sem efeito)';
      const updatedAtMs =
        typeof rec.updatedAtMs === 'number' && Number.isFinite(rec.updatedAtMs)
          ? Math.max(0, Math.round(rec.updatedAtMs))
          : 0;
      buckets.push({
        dateKey,
        monthKey: dateKey.slice(0, 7),
        trackId,
        trackTitle,
        trackAuthor,
        effectId,
        effectLabel,
        listenedSeconds,
        playCount,
        updatedAtMs,
      });
    }
    return { version, startedAtMs, buckets };
  } catch {
    return EMPTY_MONTHLY_HISTORY_SNAPSHOT;
  }
}

export interface ListenAgainItem {
  readonly track: PersonalPlaylistTrack;
  readonly playCount: number;
  readonly lastPlayedAtMs: number;
  readonly neverPlayed: boolean;
}

export interface ListenAgainSnapshot {
  readonly updatedAtMs: number;
  readonly staleDays: number;
  readonly totalHistoryCount: number;
  readonly tracks: readonly ListenAgainItem[];
}

export const EMPTY_LISTEN_AGAIN_SNAPSHOT: ListenAgainSnapshot = {
  updatedAtMs: 0,
  staleDays: 14,
  totalHistoryCount: 0,
  tracks: [],
};

export function parsePlayHistoryJson(raw: string | undefined | null): PlayHistoryEntry[] {
  if (!raw || typeof raw !== 'string') return [];
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    const out: PlayHistoryEntry[] = [];
    for (const item of parsed) {
      if (!item || typeof item !== 'object') continue;
      const obj = item as Record<string, unknown>;
      const trackId = typeof obj.trackId === 'string' ? obj.trackId.trim() : '';
      if (!trackId) continue;
      const playCount =
        typeof obj.playCount === 'number' && Number.isFinite(obj.playCount)
          ? Math.max(0, Math.round(obj.playCount))
          : 0;
      const lastPlayedAtMs =
        typeof obj.lastPlayedAtMs === 'number' && Number.isFinite(obj.lastPlayedAtMs)
          ? Math.max(0, Math.round(obj.lastPlayedAtMs))
          : 0;
      if (playCount <= 0 && lastPlayedAtMs <= 0) continue;
      out.push({ trackId, playCount, lastPlayedAtMs });
    }
    return out;
  } catch {
    return [];
  }
}

export function parseListenAgainJson(raw: string | undefined | null): ListenAgainSnapshot {
  if (!raw || typeof raw !== 'string') return EMPTY_LISTEN_AGAIN_SNAPSHOT;
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return EMPTY_LISTEN_AGAIN_SNAPSHOT;
    }
    const obj = parsed as Record<string, unknown>;
    const updatedAtMs =
      typeof obj.updatedAtMs === 'number' && Number.isFinite(obj.updatedAtMs)
        ? Math.max(0, Math.round(obj.updatedAtMs))
        : 0;
    const staleDays =
      typeof obj.staleDays === 'number' && Number.isFinite(obj.staleDays)
        ? Math.max(1, Math.round(obj.staleDays))
        : 14;
    const totalHistoryCount =
      typeof obj.totalHistoryCount === 'number' && Number.isFinite(obj.totalHistoryCount)
        ? Math.max(0, Math.round(obj.totalHistoryCount))
        : 0;
    const rawTracks = Array.isArray(obj.tracks) ? obj.tracks : [];
    const tracks: ListenAgainItem[] = [];
    for (const entry of rawTracks) {
      if (!entry || typeof entry !== 'object') continue;
      const rec = entry as Record<string, unknown>;
      const track = parsePersonalPlaylistTrack(rec.track);
      if (!track) continue;
      const playCount =
        typeof rec.playCount === 'number' && Number.isFinite(rec.playCount)
          ? Math.max(0, Math.round(rec.playCount))
          : 0;
      const lastPlayedAtMs =
        typeof rec.lastPlayedAtMs === 'number' && Number.isFinite(rec.lastPlayedAtMs)
          ? Math.max(0, Math.round(rec.lastPlayedAtMs))
          : 0;
      tracks.push({
        track,
        playCount,
        lastPlayedAtMs,
        neverPlayed: Boolean(rec.neverPlayed),
      });
    }
    return { updatedAtMs, staleDays, totalHistoryCount, tracks };
  } catch {
    return EMPTY_LISTEN_AGAIN_SNAPSHOT;
  }
}

export const EMPTY_CHANNEL_RELEASES_SNAPSHOT: ChannelReleasesSnapshot = {
  updatedAtMs: 0,
  refreshIntervalHours: 12,
  channelCount: 0,
  refreshing: false,
  items: [],
};

export function parseChannelReleasesJson(
  raw: string | undefined | null,
): ChannelReleasesSnapshot {
  if (!raw || typeof raw !== 'string') return EMPTY_CHANNEL_RELEASES_SNAPSHOT;
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return EMPTY_CHANNEL_RELEASES_SNAPSHOT;
    }
    const obj = parsed as Record<string, unknown>;
    const updatedAtMs =
      typeof obj.updatedAtMs === 'number' && Number.isFinite(obj.updatedAtMs)
        ? Math.max(0, Math.round(obj.updatedAtMs))
        : 0;
    const refreshIntervalHours =
      typeof obj.refreshIntervalHours === 'number' && Number.isFinite(obj.refreshIntervalHours)
        ? Math.max(1, Math.round(obj.refreshIntervalHours))
        : 12;
    const channelCount =
      typeof obj.channelCount === 'number' && Number.isFinite(obj.channelCount)
        ? Math.max(0, Math.round(obj.channelCount))
        : 0;
    const refreshing = Boolean(obj.refreshing);
    const rawItems = Array.isArray(obj.items) ? obj.items : [];
    const items: ChannelReleaseItem[] = [];
    const seen = new Set<string>();
    for (const entry of rawItems) {
      if (!entry || typeof entry !== 'object') continue;
      const rec = entry as Record<string, unknown>;
      const videoId = typeof rec.videoId === 'string' ? rec.videoId.trim() : '';
      const title = typeof rec.title === 'string' ? rec.title.trim() : '';
      if (!videoId || !title || seen.has(videoId)) continue;
      seen.add(videoId);
      const channelId = typeof rec.channelId === 'string' ? rec.channelId.trim() : '';
      const channelName = typeof rec.channelName === 'string' ? rec.channelName.trim() : '';
      const publishedAtMs =
        typeof rec.publishedAtMs === 'number' && Number.isFinite(rec.publishedAtMs)
          ? Math.max(0, Math.round(rec.publishedAtMs))
          : 0;
      const thumbnailUrl =
        typeof rec.thumbnailUrl === 'string' && rec.thumbnailUrl.trim()
          ? rec.thumbnailUrl.trim()
          : `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`;
      items.push({
        videoId,
        title,
        channelId,
        channelName,
        publishedAtMs,
        thumbnailUrl,
      });
    }
    return { updatedAtMs, refreshIntervalHours, channelCount, refreshing, items };
  } catch {
    return EMPTY_CHANNEL_RELEASES_SNAPSHOT;
  }
}

export function parseSavedRadiosJson(raw: string | undefined | null): SavedRadioQueue[] {
  if (!raw || typeof raw !== 'string') return [];
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    const radios: SavedRadioQueue[] = [];
    for (const entry of parsed) {
      if (!entry || typeof entry !== 'object') continue;
      const obj = entry as Record<string, unknown>;
      const id = typeof obj.id === 'string' ? obj.id.trim() : '';
      const name = typeof obj.name === 'string' ? obj.name.trim() : '';
      if (!id || !name) continue;
      const sourceUrl = typeof obj.sourceUrl === 'string' ? obj.sourceUrl.trim() : '';
      const savedAtMs =
        typeof obj.savedAtMs === 'number' && Number.isFinite(obj.savedAtMs)
          ? Math.max(0, Math.round(obj.savedAtMs))
          : 0;
      const rawTracks = Array.isArray(obj.tracks) ? obj.tracks : [];
      const tracks: SavedRadioTrack[] = [];
      for (const item of rawTracks) {
        if (!item || typeof item !== 'object') continue;
        const rec = item as Record<string, unknown>;
        const title = typeof rec.title === 'string' ? rec.title.trim() : '';
        if (!title) continue;
        const artist = typeof rec.artist === 'string' ? rec.artist.trim() : '';
        const videoId = typeof rec.videoId === 'string' ? rec.videoId.trim() : '';
        const thumbnailUrl =
          typeof rec.thumbnailUrl === 'string' && rec.thumbnailUrl.trim()
            ? rec.thumbnailUrl.trim()
            : videoId
              ? `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`
              : '';
        tracks.push({
          title,
          artist,
          videoId,
          thumbnailUrl,
          alreadyDownloaded: Boolean(rec.alreadyDownloaded),
        });
      }
      if (tracks.length === 0) continue;
      radios.push({ id, name, sourceUrl, savedAtMs, tracks });
    }
    return radios;
  } catch {
    return [];
  }
}

export interface BackupStudioPreferences {
  readonly loudnessNormEnabled: boolean;
  readonly crossfade: {
    readonly enabled: boolean;
    readonly durationSeconds: number;
  };
}

export interface BackupExportResponse {
  readonly ok: boolean;
  readonly fileName?: string;
  readonly sizeBytes?: number;
  readonly error?: string;
}

export interface BackupPreview {
  readonly ok: boolean;
  readonly error?: string;
  readonly format: string;
  readonly schemaVersion: number;
  readonly exportedAtMs: number;
  readonly appVersion: string;
  readonly playlistsCount: number;
  readonly customPresetsCount: number;
  readonly playHistoryCount: number;
  readonly monthlyBucketsCount: number;
  readonly lyricsCount: number;
  readonly savedRadiosCount: number;
  readonly catalogTracksCount: number;
  readonly matchedLocalTracksCount: number;
  readonly hasStudioPreferences: boolean;
  readonly hasLyricsSettings: boolean;
}

export interface BackupRestoreResult {
  readonly ok: boolean;
  readonly mode: 'merge' | 'replace';
  readonly error?: string;
  readonly matchedLocalTracksCount: number;
  readonly playlistsRestored: number;
  readonly customPresetsRestored: number;
  readonly playHistoryRestored: number;
  readonly monthlyBucketsRestored: number;
  readonly lyricsRestored: number;
  readonly savedRadiosRestored: number;
  readonly studioPreferences?: BackupStudioPreferences | null;
}

function toSafeCount(value: unknown): number {
  return typeof value === 'number' && Number.isFinite(value) ? Math.max(0, Math.round(value)) : 0;
}

function parseBackupStudioPreferences(raw: unknown): BackupStudioPreferences | null {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
  const obj = raw as Record<string, unknown>;
  const xfadeRaw =
    obj.crossfade && typeof obj.crossfade === 'object' && !Array.isArray(obj.crossfade)
      ? (obj.crossfade as Record<string, unknown>)
      : null;
  const durationRaw =
    xfadeRaw && typeof xfadeRaw.durationSeconds === 'number' && Number.isFinite(xfadeRaw.durationSeconds)
      ? Math.round(xfadeRaw.durationSeconds)
      : 4;
  return {
    loudnessNormEnabled: obj.loudnessNormEnabled === false ? false : true,
    crossfade: {
      enabled: Boolean(xfadeRaw?.enabled),
      durationSeconds: Math.min(12, Math.max(2, durationRaw)),
    },
  };
}

export function parseBackupExportResponseJson(
  raw: string | undefined | null,
): BackupExportResponse {
  if (!raw || typeof raw !== 'string') {
    return { ok: false, error: 'Não foi possível exportar o backup.' };
  }
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return { ok: false, error: 'Resposta inválida ao exportar o backup.' };
    }
    const obj = parsed as Record<string, unknown>;
    const ok = Boolean(obj.ok);
    const fileName = typeof obj.fileName === 'string' ? obj.fileName.trim() : undefined;
    const sizeBytes =
      typeof obj.sizeBytes === 'number' && Number.isFinite(obj.sizeBytes)
        ? Math.max(0, Math.round(obj.sizeBytes))
        : undefined;
    const error = typeof obj.error === 'string' ? obj.error.trim() : undefined;
    return { ok, fileName, sizeBytes, error };
  } catch {
    return { ok: false, error: 'Resposta inválida ao exportar o backup.' };
  }
}

export function parseBackupPreviewJson(raw: string | undefined | null): BackupPreview {
  const invalid = (error: string): BackupPreview => ({
    ok: false,
    error,
    format: '',
    schemaVersion: 0,
    exportedAtMs: 0,
    appVersion: '',
    playlistsCount: 0,
    customPresetsCount: 0,
    playHistoryCount: 0,
    monthlyBucketsCount: 0,
    lyricsCount: 0,
    savedRadiosCount: 0,
    catalogTracksCount: 0,
    matchedLocalTracksCount: 0,
    hasStudioPreferences: false,
    hasLyricsSettings: false,
  });
  if (!raw || typeof raw !== 'string') {
    return invalid('Arquivo de backup inválido.');
  }
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return invalid('Arquivo de backup inválido.');
    }
    const obj = parsed as Record<string, unknown>;
    const ok = Boolean(obj.ok);
    const error = typeof obj.error === 'string' && obj.error.trim() ? obj.error.trim() : undefined;
    if (!ok) {
      return invalid(error ?? 'Arquivo de backup inválido.');
    }
    return {
      ok: true,
      format: typeof obj.format === 'string' ? obj.format.trim() : '',
      schemaVersion: toSafeCount(obj.schemaVersion),
      exportedAtMs: toSafeCount(obj.exportedAtMs),
      appVersion: typeof obj.appVersion === 'string' ? obj.appVersion.trim() : '',
      playlistsCount: toSafeCount(obj.playlistsCount),
      customPresetsCount: toSafeCount(obj.customPresetsCount),
      playHistoryCount: toSafeCount(obj.playHistoryCount),
      monthlyBucketsCount: toSafeCount(obj.monthlyBucketsCount),
      lyricsCount: toSafeCount(obj.lyricsCount),
      savedRadiosCount: toSafeCount(obj.savedRadiosCount),
      catalogTracksCount: toSafeCount(obj.catalogTracksCount),
      matchedLocalTracksCount: toSafeCount(obj.matchedLocalTracksCount),
      hasStudioPreferences: Boolean(obj.hasStudioPreferences),
      hasLyricsSettings: Boolean(obj.hasLyricsSettings),
    };
  } catch {
    return invalid('Não foi possível ler os dados do backup.');
  }
}

export function parseBackupRestoreResultJson(
  raw: string | undefined | null,
  fallbackMode: 'merge' | 'replace' = 'merge',
): BackupRestoreResult {
  const invalid = (error: string): BackupRestoreResult => ({
    ok: false,
    mode: fallbackMode,
    error,
    matchedLocalTracksCount: 0,
    playlistsRestored: 0,
    customPresetsRestored: 0,
    playHistoryRestored: 0,
    monthlyBucketsRestored: 0,
    lyricsRestored: 0,
    savedRadiosRestored: 0,
    studioPreferences: null,
  });
  if (!raw || typeof raw !== 'string') {
    return invalid('Não foi possível restaurar o backup.');
  }
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return invalid('Resposta inválida ao restaurar o backup.');
    }
    const obj = parsed as Record<string, unknown>;
    const mode = obj.mode === 'replace' ? 'replace' : obj.mode === 'merge' ? 'merge' : fallbackMode;
    const ok = Boolean(obj.ok);
    const error = typeof obj.error === 'string' && obj.error.trim() ? obj.error.trim() : undefined;
    if (!ok) {
      return { ...invalid(error ?? 'Não foi possível restaurar o backup.'), mode };
    }
    return {
      ok: true,
      mode,
      matchedLocalTracksCount: toSafeCount(obj.matchedLocalTracksCount),
      playlistsRestored: toSafeCount(obj.playlistsRestored),
      customPresetsRestored: toSafeCount(obj.customPresetsRestored),
      playHistoryRestored: toSafeCount(obj.playHistoryRestored),
      monthlyBucketsRestored: toSafeCount(obj.monthlyBucketsRestored),
      lyricsRestored: toSafeCount(obj.lyricsRestored),
      savedRadiosRestored: toSafeCount(obj.savedRadiosRestored),
      studioPreferences: parseBackupStudioPreferences(obj.studioPreferences),
    };
  } catch {
    return invalid('Resposta inválida ao restaurar o backup.');
  }
}
