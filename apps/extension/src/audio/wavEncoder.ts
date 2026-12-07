export const TARGET_PEAK_DBTP = -1;
export const TARGET_PEAK_LINEAR = 10 ** (TARGET_PEAK_DBTP / 20);

export interface AudioBufferLike {
  readonly sampleRate: number;
  readonly numberOfChannels: number;
  readonly length: number;
  getChannelData(channel: number): Float32Array;
}

export interface NormalizationResult {
  readonly channels: Float32Array[];
  readonly peakBefore: number;
  readonly peakAfter: number;
  readonly gainApplied: number;
}

export interface WavEncodeOptions {
  readonly normalize?: boolean;
  readonly targetPeakLinear?: number;
}

export function measurePeak(channels: readonly Float32Array[]): number {
  let peak = 0;
  for (const channel of channels) {
    for (let i = 0; i < channel.length; i++) {
      const sample = channel[i] ?? 0;
      if (!Number.isFinite(sample)) {
        continue;
      }
      const abs = Math.abs(sample);
      if (abs > peak) {
        peak = abs;
      }
    }
  }
  return peak;
}

export function normalizeChannels(
  channels: readonly Float32Array[],
  targetPeakLinear: number = TARGET_PEAK_LINEAR,
): NormalizationResult {
  if (!Number.isFinite(targetPeakLinear) || targetPeakLinear <= 0 || targetPeakLinear > 1) {
    throw new RangeError(
      `Pico alvo inválido para normalização: ${String(targetPeakLinear)}. Esperado entre 0 e 1.`,
    );
  }

  const peakBefore = measurePeak(channels);
  if (peakBefore === 0) {
    return {
      channels: channels.map((ch) => new Float32Array(ch.length)),
      peakBefore: 0,
      peakAfter: 0,
      gainApplied: 1,
    };
  }

  const gainApplied = targetPeakLinear / peakBefore;
  const normalized = channels.map((ch) => {
    const out = new Float32Array(ch.length);
    for (let i = 0; i < ch.length; i++) {
      const sample = ch[i] ?? 0;
      out[i] = Number.isFinite(sample) ? sample * gainApplied : 0;
    }
    return out;
  });

  const peakAfter = measurePeak(normalized);

  return {
    channels: normalized,
    peakBefore,
    peakAfter,
    gainApplied,
  };
}

function writeAscii(view: DataView, offset: number, text: string): void {
  for (let i = 0; i < text.length; i++) {
    view.setUint8(offset + i, text.charCodeAt(i));
  }
}

export function encodeWavFromChannels(
  channels: readonly Float32Array[],
  sampleRate: number,
  options: WavEncodeOptions = {},
): ArrayBuffer {
  if (channels.length < 1) {
    throw new RangeError('É necessário ao menos 1 canal para codificar WAV.');
  }
  if (!Number.isFinite(sampleRate) || sampleRate <= 0) {
    throw new RangeError(`Taxa de amostragem inválida para WAV: ${String(sampleRate)}.`);
  }

  const firstChannel = channels[0]!;
  const numFrames = firstChannel.length;
  for (let ch = 1; ch < channels.length; ch++) {
    if (channels[ch]!.length !== numFrames) {
      throw new RangeError('Todos os canais de áudio devem ter o mesmo comprimento.');
    }
  }

  const shouldNormalize = options.normalize !== false;
  const processedChannels = shouldNormalize
    ? normalizeChannels(channels, options.targetPeakLinear ?? TARGET_PEAK_LINEAR).channels
    : channels;

  const numChannels = processedChannels.length;
  const integerSampleRate = Math.round(sampleRate);
  const bitsPerSample = 16;
  const blockAlign = numChannels * (bitsPerSample / 8);
  const byteRate = integerSampleRate * blockAlign;
  const dataSize = numFrames * blockAlign;
  const totalSize = 44 + dataSize;

  const buffer = new ArrayBuffer(totalSize);
  const view = new DataView(buffer);

  writeAscii(view, 0, 'RIFF');
  view.setUint32(4, 36 + dataSize, true);
  writeAscii(view, 8, 'WAVE');
  writeAscii(view, 12, 'fmt ');
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, numChannels, true);
  view.setUint32(24, integerSampleRate, true);
  view.setUint32(28, byteRate, true);
  view.setUint16(32, blockAlign, true);
  view.setUint16(34, bitsPerSample, true);
  writeAscii(view, 36, 'data');
  view.setUint32(40, dataSize, true);

  let offset = 44;
  for (let frame = 0; frame < numFrames; frame++) {
    for (let ch = 0; ch < numChannels; ch++) {
      const raw = processedChannels[ch]![frame] ?? 0;
      const safe = Number.isFinite(raw) ? Math.max(-1, Math.min(1, raw)) : 0;
      const pcm16 = safe < 0 ? Math.round(safe * 32768) : Math.round(safe * 32767);
      view.setInt16(offset, Math.max(-32768, Math.min(32767, pcm16)), true);
      offset += 2;
    }
  }

  return buffer;
}

export function extractChannelsFromBuffer(buffer: AudioBufferLike): Float32Array[] {
  const channels: Float32Array[] = [];
  for (let ch = 0; ch < buffer.numberOfChannels; ch++) {
    channels.push(buffer.getChannelData(ch));
  }
  return channels;
}

export function encodeWavFromAudioBuffer(
  buffer: AudioBufferLike,
  options: WavEncodeOptions = {},
): ArrayBuffer {
  return encodeWavFromChannels(extractChannelsFromBuffer(buffer), buffer.sampleRate, options);
}

export function encodeWavBlob(
  buffer: AudioBufferLike,
  options: WavEncodeOptions = {},
): Blob {
  const wav = encodeWavFromAudioBuffer(buffer, options);
  return new Blob([wav], { type: 'audio/wav' });
}
