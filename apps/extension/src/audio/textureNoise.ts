/**
 * Etapa 6.4: texturas da Fita Cassete geradas 100% por código.
 * - Chiado de fita: ruído branco filtrado nos agudos.
 * - Wow/flutter: atraso (DelayNode) modulado por duas ondas lentas, como uma fita que oscila.
 * O buffer é curto e toca em loop; o sorteio usa semente fixa para os testes.
 * A chuva usa gravações CC0 de verdade (ver rainTextures.ts).
 */

export const TEXTURE_CONFIG = {
  /** Duração do loop de ruído (s). Longa o bastante para não soar repetida. */
  loopSeconds: 8,
  /**
   * Ganho do chiado de fita com tapeHiss = 1. Fita de verdade chia baixinho: com o preset
   * (0,45) o chiado fica perto de -62 dBFS, só aparece nos trechos calmos.
   */
  tapeHissMaxGain: 0.012,
  tapeHissHighPassHz: 1500,
  tapeHissLowPassHz: 7000,
  /** Atraso base do wow/flutter (s) e o quanto ele oscila com wowFlutter = 1. */
  wowBaseDelaySeconds: 0.012,
  wowRateHz: 0.55,
  /** ~1,6 % de desvio de afinação no pico com wowFlutter = 1 (a fita "ondula" de leve). */
  wowDepthSeconds: 0.0046,
  flutterRateHz: 6.5,
  /** ~0,3 % de desvio rápido com wowFlutter = 1. */
  flutterDepthSeconds: 0.000073,
} as const;

/** Gerador pseudoaleatório com semente fixa (mulberry32). */
export function createSeededRandom(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** Ruído branco estéreo (-1..1 → RMS ~0,58, reduzido para RMS ~0,25). */
export function generateHissSamples(
  frames: number,
  seed = 0x5eed,
): [Float32Array<ArrayBuffer>, Float32Array<ArrayBuffer>] {
  const random = createSeededRandom(seed);
  const left = new Float32Array(frames);
  const right = new Float32Array(frames);
  for (let i = 0; i < frames; i++) {
    left[i] = (random() * 2 - 1) * 0.43;
    right[i] = (random() * 2 - 1) * 0.43;
  }
  return [left, right];
}

export function createStereoBuffer(
  context: BaseAudioContext,
  channels: readonly [Float32Array<ArrayBuffer>, Float32Array<ArrayBuffer>],
): AudioBuffer {
  const frames = channels[0].length;
  const buffer = context.createBuffer(2, frames, context.sampleRate);
  buffer.getChannelData(0).set(channels[0]);
  buffer.getChannelData(1).set(channels[1]);
  return buffer;
}
