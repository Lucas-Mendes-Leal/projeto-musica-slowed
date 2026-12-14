/**
 * Etapa 6.4: chuva e tempestade de verdade (gravações CC0, créditos em public/textures/CREDITOS.md).
 * Os loops já vêm filtrados e com volume padronizado por scripts/build_rain_textures.py; aqui só
 * baixamos o arquivo da própria extensão, decodificamos uma vez e calculamos o volume certo para
 * a chuva ficar sempre no mesmo lugar em relação à música (aprovado de ouvido pelo usuário).
 */

export type RainTextureKind = 'rain' | 'storm';

export const RAIN_TEXTURES = {
  rain: { path: 'textures/rain-calm.ogg', lufs: -20 },
  storm: { path: 'textures/rain-storm.ogg', lufs: -24 },
} as const satisfies Record<RainTextureKind, { path: string; lufs: number }>;

export const RAIN_LEVEL_CONFIG = {
  /** Com nível 0,5 a chuva fica 14 LU abaixo da música (escolhido de ouvido nas prévias). */
  offsetLuAtHalf: -14,
  /** Volume da música assumido antes da primeira medida (LUFS). */
  initialMusicLufs: -16,
  /** Faixa aceita para o volume medido da música (evita chuva sumindo ou explodindo). */
  minMusicLufs: -40,
  maxMusicLufs: -6,
  /**
   * Medida da música a cada 200 ms numa janela de ~0,35 s. A média é feita em dB e é
   * assimétrica: quando a música acalma a chuva desce rápido (~0,8 s); quando a música cresce
   * ela sobe com calma (~2,5 s), para não "pular" em cada batida. (Teste de ouvido: com média
   * lenta de 4 s em potência a chuva levava ~18 s para baixar depois de um refrão.)
   */
  meterIntervalMs: 200,
  meterWindowSize: 16384,
  meterRiseSeconds: 2.5,
  meterFallSeconds: 0.8,
  /** Teto do ganho: os loops têm pico ≤ 0,7, então a chuva sozinha nunca passa de 0 dBFS. */
  maxGain: 1,
} as const;

/**
 * Ganho linear da chuva para um nível (0–1) e o volume atual da música. Cada dobro do nível
 * soma 6 dB: 0,5 → 14 LU abaixo da música, 1 → 8 LU abaixo.
 */
export function computeRainGain(kind: RainTextureKind, level: number, musicLufs: number): number {
  if (!Number.isFinite(level) || level <= 0) return 0;
  const music = Math.min(
    RAIN_LEVEL_CONFIG.maxMusicLufs,
    Math.max(RAIN_LEVEL_CONFIG.minMusicLufs, Number.isFinite(musicLufs) ? musicLufs : RAIN_LEVEL_CONFIG.initialMusicLufs),
  );
  const offset = RAIN_LEVEL_CONFIG.offsetLuAtHalf + 20 * Math.log10(level / 0.5);
  const gainDb = music + offset - RAIN_TEXTURES[kind].lufs;
  return Math.min(RAIN_LEVEL_CONFIG.maxGain, 10 ** (gainDb / 20));
}

/**
 * Um passo da média do volume da música (em LUFS). A primeira medida vale direto (sem partir
 * de um chute), depois sobe devagar e desce rápido.
 */
export function smoothMusicLoudness(
  previous: number | null,
  measured: number,
  stepSeconds: number,
): number {
  if (previous === null || !Number.isFinite(previous)) return measured;
  const tau =
    measured > previous ? RAIN_LEVEL_CONFIG.meterRiseSeconds : RAIN_LEVEL_CONFIG.meterFallSeconds;
  return previous + (1 - Math.exp(-stepSeconds / tau)) * (measured - previous);
}

type UrlResolver = (path: string) => string | null;

interface RuntimeLike {
  getURL?: (path: string) => string;
}

function defaultResolver(path: string): string | null {
  const scope = globalThis as unknown as {
    chrome?: { runtime?: RuntimeLike };
    browser?: { runtime?: RuntimeLike };
  };
  const runtime = scope.chrome?.runtime ?? scope.browser?.runtime;
  if (runtime && typeof runtime.getURL === 'function') {
    try {
      return runtime.getURL(path);
    } catch {
      return null;
    }
  }
  return null;
}

interface AndroidTextureBridge {
  readTextureBase64?: (fileName: string) => string;
}

/**
 * Etapa 6.5: no APK não existe `chrome.runtime`; o app entrega o loop pela ponte
 * `SlowCoreAndroid.readTextureBase64` (funciona em todas as abas, sem esbarrar em CORS/CSP
 * do YouTube). Devolve null fora do APK ou se o app não tiver o arquivo.
 */
function readFromAndroidBridge(path: string): ArrayBuffer | null {
  const bridge = (globalThis as unknown as { SlowCoreAndroid?: AndroidTextureBridge }).SlowCoreAndroid;
  if (!bridge || typeof bridge.readTextureBase64 !== 'function') return null;
  try {
    const base64 = bridge.readTextureBase64(path.replace(/^textures\//, ''));
    if (typeof base64 !== 'string' || base64 === '' || typeof atob !== 'function') return null;
    const binary = atob(base64);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
    return bytes.buffer;
  } catch {
    return null;
  }
}

let resolveUrl: UrlResolver = defaultResolver;
const decoded = new Map<RainTextureKind, AudioBuffer>();
const pending = new Map<RainTextureKind, Promise<AudioBuffer | null>>();

/**
 * Troca de onde vêm os arquivos (testes). Sem endereço e fora do APK, a chuva simplesmente
 * não toca: o resto do efeito continua normal.
 */
export function setRainTextureUrlResolver(resolver: UrlResolver | null): void {
  resolveUrl = resolver ?? defaultResolver;
  decoded.clear();
  pending.clear();
}

export function getLoadedRainTexture(kind: RainTextureKind): AudioBuffer | null {
  return decoded.get(kind) ?? null;
}

/** Baixa e decodifica o loop uma vez (o AudioBuffer serve para qualquer AudioContext). */
export function loadRainTexture(
  context: BaseAudioContext,
  kind: RainTextureKind,
): Promise<AudioBuffer | null> {
  const ready = decoded.get(kind);
  if (ready) return Promise.resolve(ready);
  const inFlight = pending.get(kind);
  if (inFlight) return inFlight;

  const path = RAIN_TEXTURES[kind].path;
  const url = resolveUrl(path);
  let bytesPromise: Promise<ArrayBuffer>;
  if (url && typeof fetch === 'function') {
    bytesPromise = fetch(url).then((response) =>
      response.ok ? response.arrayBuffer() : Promise.reject(new Error(String(response.status))),
    );
  } else {
    const fromApp = readFromAndroidBridge(path);
    if (!fromApp) return Promise.resolve(null);
    bytesPromise = Promise.resolve(fromApp);
  }
  const promise = bytesPromise
    .then((bytes) => context.decodeAudioData(bytes))
    .then((buffer) => {
      decoded.set(kind, buffer);
      return buffer;
    })
    .catch(() => {
      pending.delete(kind);
      return null;
    });
  pending.set(kind, promise);
  return promise;
}

export const LOUDNESS_NORMALIZATION_CONFIG = {
  targetLufs: -14,
  maxBoostDb: 6,
  maxCutDb: -18,
  peakCeilingDbfs: -1,
  absoluteGateLufs: -70,
  relativeGateOffsetLu: -10,
  blockDurationSeconds: 0.4,
  minValidLufs: -39.5,
} as const;

export function computeNormalizationGainDb(
  measuredLufs: number | null | undefined,
  peakLinear?: number | null,
): number {
  if (
    measuredLufs === null ||
    measuredLufs === undefined ||
    !Number.isFinite(measuredLufs) ||
    measuredLufs <= LOUDNESS_NORMALIZATION_CONFIG.minValidLufs
  ) {
    return 0;
  }
  const delta = LOUDNESS_NORMALIZATION_CONFIG.targetLufs - measuredLufs;
  const rawClamped = Math.min(
    LOUDNESS_NORMALIZATION_CONFIG.maxBoostDb,
    Math.max(LOUDNESS_NORMALIZATION_CONFIG.maxCutDb, delta),
  );
  if (
    rawClamped > 0 &&
    typeof peakLinear === 'number' &&
    Number.isFinite(peakLinear) &&
    peakLinear > 0
  ) {
    const peakDbfs = 20 * Math.log10(peakLinear);
    const safeBoostDb = Math.max(0, LOUDNESS_NORMALIZATION_CONFIG.peakCeilingDbfs - peakDbfs);
    return Math.min(rawClamped, safeBoostDb);
  }
  return rawClamped;
}

export function computeNormalizationGainLinear(
  measuredLufs: number | null | undefined,
  enabled: boolean,
  peakLinear?: number | null,
): number {
  if (!enabled) return 1;
  const db = computeNormalizationGainDb(measuredLufs, peakLinear);
  return db === 0 ? 1 : Math.pow(10, db / 20);
}

/**
 * Mede volume percebido (BS.1770-4, -14 LUFS) e pico máximo absoluto na mesma passada,
 * evitando acionar o limiter sem necessidade em faixas dinâmicas com picos altos.
 */
export function measureLoudnessAndPeak(
  channels: readonly Float32Array[],
  sampleRate: number,
): { readonly lufs: number; readonly peakLinear: number } {
  if (channels.length === 0) {
    return { lufs: RAIN_LEVEL_CONFIG.minMusicLufs, peakLinear: 0 };
  }
  const safeRate =
    Number.isFinite(sampleRate) && sampleRate > 0 ? sampleRate : 48000;
  const maxLength = channels.reduce((acc, ch) => Math.max(acc, ch.length), 0);
  if (maxLength === 0) {
    return { lufs: RAIN_LEVEL_CONFIG.minMusicLufs, peakLinear: 0 };
  }

  const blockSize = Math.max(
    1,
    Math.min(
      maxLength,
      Math.round(safeRate * LOUDNESS_NORMALIZATION_CONFIG.blockDurationSeconds),
    ),
  );
  const blockCount = Math.ceil(maxLength / blockSize);
  const blockPowerSums = new Float64Array(blockCount);

  // Coeficientes do BS.1770 para 48 kHz; em 44,1 kHz o erro fica abaixo de 0,5 dB.
  const b1 = [1.53512485958697, -2.69169618940638, 1.19839281085285];
  const a1 = [-1.69065929318241, 0.73248077421585];
  const b2 = [1, -2, 1];
  const a2 = [-1.99004745483398, 0.99007225036621];

  let peakLinear = 0;

  for (const data of channels) {
    if (data.length === 0) continue;
    let x1 = 0, x2 = 0, y1 = 0, y2 = 0, u1 = 0, u2 = 0, z1 = 0, z2 = 0;
    let blockIndex = 0;
    let blockSum = 0;
    let samplesInBlock = 0;

    for (let i = 0; i < data.length; i++) {
      const x = data[i] ?? 0;
      const absX = x < 0 ? -x : x;
      if (absX > peakLinear) peakLinear = absX;
      const y = b1[0]! * x + b1[1]! * x1 + b1[2]! * x2 - a1[0]! * y1 - a1[1]! * y2;
      x2 = x1; x1 = x; y2 = y1; y1 = y;
      const z = b2[0]! * y + b2[1]! * u1 + b2[2]! * u2 - a2[0]! * z1 - a2[1]! * z2;
      u2 = u1; u1 = y; z2 = z1; z1 = z;

      blockSum += z * z;
      samplesInBlock++;

      if (samplesInBlock === blockSize || i === data.length - 1) {
        blockPowerSums[blockIndex]! += blockSum / samplesInBlock;
        blockIndex++;
        blockSum = 0;
        samplesInBlock = 0;
      }
    }
  }

  // Porta absoluta (-70 LUFS): ignora silêncio total e pausas
  const absThresholdPower = Math.pow(
    10,
    (LOUDNESS_NORMALIZATION_CONFIG.absoluteGateLufs + 0.691) / 10,
  );
  let absSum = 0;
  let absCount = 0;
  for (let b = 0; b < blockCount; b++) {
    const p = blockPowerSums[b]!;
    if (p >= absThresholdPower) {
      absSum += p;
      absCount++;
    }
  }
  if (absCount === 0 || absSum <= 0) {
    return { lufs: RAIN_LEVEL_CONFIG.minMusicLufs, peakLinear };
  }

  // Porta relativa (-10 LU abaixo da média não silenciada)
  const relThresholdPower =
    (absSum / absCount) *
    Math.pow(10, LOUDNESS_NORMALIZATION_CONFIG.relativeGateOffsetLu / 10);
  let gatedSum = 0;
  let gatedCount = 0;
  for (let b = 0; b < blockCount; b++) {
    const p = blockPowerSums[b]!;
    if (p >= absThresholdPower && p >= relThresholdPower) {
      gatedSum += p;
      gatedCount++;
    }
  }
  if (gatedCount === 0 || gatedSum <= 0) {
    return { lufs: RAIN_LEVEL_CONFIG.minMusicLufs, peakLinear };
  }
  const lufs = Math.max(
    RAIN_LEVEL_CONFIG.minMusicLufs,
    -0.691 + 10 * Math.log10(gatedSum / gatedCount),
  );
  return { lufs, peakLinear };
}

/**
 * Volume percebido (LUFS com descarte de trechos silenciosos, BS.1770-4):
 * usa blocos de 400 ms, corte absoluto (-70 LUFS) e relativo (-10 LU).
 */
export function measureLoudnessLufs(
  channels: readonly Float32Array[],
  sampleRate: number,
): number {
  return measureLoudnessAndPeak(channels, sampleRate).lufs;
}
