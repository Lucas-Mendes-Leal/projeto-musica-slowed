export type AndroidTabName = 'local' | 'youtube' | 'youtube-music' | 'web';

export interface SlowCoreAndroidMediaControl {
  play(): boolean;
  pause(): boolean;
  toggle(): boolean;
  stop(): boolean;
}

export interface SlowCoreAndroidBridge {
  saveWavFile?(base64Data: string, filename: string): boolean;
  saveJsonFile?(jsonText: string, filename: string): boolean;
  notifyPlaybackState?(isPlaying: boolean, title: string): void;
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
  /**
   * Pedido da Bolha (Etapa 5C.1) em JSON; "" quando não há. O app só entrega à página do
   * endereço pedido (por isso recebe o endereço atual) e uma única vez.
   */
  consumePendingHandoff?(pageUrl: string): string;
}

export interface AndroidBridgeGlobalScope {
  readonly SlowCoreAndroid?: SlowCoreAndroidBridge;
  __SLOWCORE_ANDROID_CONTROL__?: SlowCoreAndroidMediaControl;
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
