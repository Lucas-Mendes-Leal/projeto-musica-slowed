import type { ReverbRoomType } from '@slowcore/audio-presets';

export type ActiveReverbRoomType = Exclude<ReverbRoomType, 'none'>;

export interface ImpulseResponseProfile {
  readonly room: ActiveReverbRoomType;
  readonly durationSeconds: number;
  readonly decay: number;
  readonly preDelaySeconds: number;
  readonly damping: number;
  readonly stereoWidth: number;
}

export const DEFAULT_IMPULSE_SEED = 0x534c4f57;
const RIGHT_CHANNEL_SEED_XOR = 0x9e3779b9;
const TARGET_IR_PEAK = 0.5;

export const IMPULSE_RESPONSE_PROFILES: Readonly<
  Record<ActiveReverbRoomType, ImpulseResponseProfile>
> = {
  room: {
    room: 'room',
    durationSeconds: 1.1,
    decay: 3.2,
    preDelaySeconds: 0.008,
    damping: 0.35,
    stereoWidth: 0.65,
  },
  hall: {
    room: 'hall',
    durationSeconds: 2.4,
    decay: 2.6,
    preDelaySeconds: 0.022,
    damping: 0.45,
    stereoWidth: 0.85,
  },
  cathedral: {
    room: 'cathedral',
    durationSeconds: 3.8,
    decay: 2.1,
    preDelaySeconds: 0.038,
    damping: 0.55,
    stereoWidth: 0.95,
  },
  dream: {
    room: 'dream',
    durationSeconds: 3.2,
    decay: 1.9,
    preDelaySeconds: 0.03,
    damping: 0.62,
    stereoWidth: 1.0,
  },
};

export function getReverbTailSeconds(room: ReverbRoomType): number {
  if (room === 'none') {
    return 0;
  }
  return IMPULSE_RESPONSE_PROFILES[room].durationSeconds;
}

function createMulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = Math.imul(state ^ (state >>> 15), 1 | state);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export function generateImpulseResponseChannels(
  room: ActiveReverbRoomType,
  sampleRate: number,
  seed: number = DEFAULT_IMPULSE_SEED,
): [Float32Array, Float32Array] {
  if (!Number.isFinite(sampleRate) || sampleRate <= 0) {
    throw new RangeError(
      `Taxa de amostragem inválida para Impulse Response: ${String(sampleRate)}.`,
    );
  }

  const profile = IMPULSE_RESPONSE_PROFILES[room];
  const totalSamples = Math.max(1, Math.round(profile.durationSeconds * sampleRate));
  const preDelaySamples = Math.min(
    totalSamples - 1,
    Math.max(0, Math.round(profile.preDelaySeconds * sampleRate)),
  );
  const tailLength = Math.max(1, totalSamples - preDelaySamples);

  const left = new Float32Array(totalSamples);
  const right = new Float32Array(totalSamples);

  const randLeft = createMulberry32(seed);
  const randRight = createMulberry32((seed ^ RIGHT_CHANNEL_SEED_XOR) >>> 0);

  let lpLeft = 0;
  let lpRight = 0;
  const damping = profile.damping;
  const inputWeight = 1 - damping;
  const width = profile.stereoWidth;

  let maxAbs = 0;

  for (let i = preDelaySamples; i < totalSamples; i++) {
    const progress = (i - preDelaySamples) / tailLength;
    const envelope = (1 - progress) ** profile.decay;

    const whiteLeft = (randLeft() * 2 - 1) * envelope;
    const whiteRight = (randRight() * 2 - 1) * envelope;

    lpLeft = lpLeft * damping + whiteLeft * inputWeight;
    lpRight = lpRight * damping + whiteRight * inputWeight;

    const mid = 0.5 * (lpLeft + lpRight);
    const side = 0.5 * (lpLeft - lpRight);

    const outLeft = mid + side * width;
    const outRight = mid - side * width;

    left[i] = outLeft;
    right[i] = outRight;

    const absL = Math.abs(outLeft);
    const absR = Math.abs(outRight);
    if (absL > maxAbs) maxAbs = absL;
    if (absR > maxAbs) maxAbs = absR;
  }

  if (maxAbs > 0) {
    const scale = TARGET_IR_PEAK / maxAbs;
    for (let i = preDelaySamples; i < totalSamples; i++) {
      left[i] = (left[i] ?? 0) * scale;
      right[i] = (right[i] ?? 0) * scale;
    }
  }

  return [left, right];
}

const MAX_CACHED_IR_CHANNELS = 16;
const impulseChannelsCache = new Map<string, readonly [Float32Array, Float32Array]>();
const impulseBufferCache = new WeakMap<object, Map<string, AudioBuffer>>();

export function clearImpulseResponseCache(): void {
  impulseChannelsCache.clear();
}

function getOrGenerateImpulseChannels(
  room: ActiveReverbRoomType,
  sampleRate: number,
  seed: number,
): readonly [Float32Array, Float32Array] {
  const key = `${room}:${sampleRate}:${seed}`;
  const cached = impulseChannelsCache.get(key);
  if (cached) {
    return cached;
  }
  const generated = generateImpulseResponseChannels(room, sampleRate, seed);
  if (impulseChannelsCache.size >= MAX_CACHED_IR_CHANNELS) {
    const oldestKey = impulseChannelsCache.keys().next().value;
    if (oldestKey !== undefined) {
      impulseChannelsCache.delete(oldestKey);
    }
  }
  impulseChannelsCache.set(key, generated);
  return generated;
}

export function createImpulseResponseBuffer(
  context: Pick<BaseAudioContext, 'createBuffer' | 'sampleRate'>,
  room: ActiveReverbRoomType,
  seed: number = DEFAULT_IMPULSE_SEED,
): AudioBuffer {
  const key = `${room}:${context.sampleRate}:${seed}`;
  let perContext = impulseBufferCache.get(context);
  const cachedBuffer = perContext?.get(key);
  if (cachedBuffer) {
    return cachedBuffer;
  }

  const [left, right] = getOrGenerateImpulseChannels(room, context.sampleRate, seed);
  const buffer = context.createBuffer(2, left.length, context.sampleRate);
  buffer.getChannelData(0).set(left);
  buffer.getChannelData(1).set(right);

  if (!perContext) {
    perContext = new Map<string, AudioBuffer>();
    impulseBufferCache.set(context, perContext);
  }
  perContext.set(key, buffer);
  return buffer;
}
