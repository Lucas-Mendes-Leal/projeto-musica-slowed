import { describe, expect, it } from 'vitest';
import {
  TARGET_PEAK_LINEAR,
  encodeWavBlob,
  encodeWavFromAudioBuffer,
  encodeWavFromChannels,
  measurePeak,
  normalizeChannels,
} from '../../src/audio/wavEncoder.js';

function createSyntheticSineChannels(
  frequencyHz: number,
  durationSeconds: number,
  sampleRate: number,
  amplitude: number,
): [Float32Array, Float32Array] {
  const length = Math.round(durationSeconds * sampleRate);
  const left = new Float32Array(length);
  const right = new Float32Array(length);
  for (let i = 0; i < length; i++) {
    const angle = (2 * Math.PI * frequencyHz * i) / sampleRate;
    left[i] = Math.sin(angle) * amplitude;
    right[i] = Math.cos(angle) * amplitude;
  }
  return [left, right];
}

function readAscii(view: DataView, offset: number, length: number): string {
  let out = '';
  for (let i = 0; i < length; i++) {
    out += String.fromCharCode(view.getUint8(offset + i));
  }
  return out;
}

describe('wavEncoder', () => {
  it('normaliza sinal quente para -1 dBTP sem mutar entrada e preserva silencio puro', () => {
    const hot = createSyntheticSineChannels(440, 0.1, 44100, 1.8);
    const originalPeak = measurePeak(hot);
    expect(originalPeak).toBeGreaterThan(1.75);

    const normalized = normalizeChannels(hot);
    expect(measurePeak(hot)).toBe(originalPeak);
    expect(normalized.peakBefore).toBe(originalPeak);
    expect(normalized.peakAfter).toBeCloseTo(TARGET_PEAK_LINEAR, 4);
    expect(normalized.peakAfter).toBeLessThanOrEqual(1.0);
    expect(normalized.gainApplied).toBeLessThan(1.0);

    const silence = [new Float32Array(256), new Float32Array(256)];
    const normalizedSilence = normalizeChannels(silence);
    expect(normalizedSilence.peakBefore).toBe(0);
    expect(normalizedSilence.peakAfter).toBe(0);
    expect(normalizedSilence.gainApplied).toBe(1);
  });

  it('codifica WAV PCM 16-bit estereo com cabecalho RIFF/WAVE valido', () => {
    const sampleRate = 44100;
    const channels = createSyntheticSineChannels(440, 0.25, sampleRate, 0.5);
    const numFrames = channels[0].length;
    const wav = encodeWavFromChannels(channels, sampleRate);
    const view = new DataView(wav);

    const expectedDataBytes = numFrames * 2 * 2;
    expect(wav.byteLength).toBe(44 + expectedDataBytes);
    expect(readAscii(view, 0, 4)).toBe('RIFF');
    expect(view.getUint32(4, true)).toBe(36 + expectedDataBytes);
    expect(readAscii(view, 8, 4)).toBe('WAVE');
    expect(readAscii(view, 12, 4)).toBe('fmt ');
    expect(view.getUint32(16, true)).toBe(16);
    expect(view.getUint16(20, true)).toBe(1);
    expect(view.getUint16(22, true)).toBe(2);
    expect(view.getUint32(24, true)).toBe(sampleRate);
    expect(view.getUint32(28, true)).toBe(sampleRate * 4);
    expect(view.getUint16(32, true)).toBe(4);
    expect(view.getUint16(34, true)).toBe(16);
    expect(readAscii(view, 36, 4)).toBe('data');
    expect(view.getUint32(40, true)).toBe(expectedDataBytes);
  });

  it('faz clamp seguro de amostras extremas sem overflow quando normalize e false', () => {
    const extreme = [
      new Float32Array([5.0, -5.0, 0.0]),
      new Float32Array([-3.5, 3.5, 0.25]),
    ];
    const wav = encodeWavFromChannels(extreme, 48000, { normalize: false });
    const view = new DataView(wav);

    // Frame 0: L=+5.0 -> 32767, R=-3.5 -> -32768
    expect(view.getInt16(44, true)).toBe(32767);
    expect(view.getInt16(46, true)).toBe(-32768);
    // Frame 1: L=-5.0 -> -32768, R=+3.5 -> 32767
    expect(view.getInt16(48, true)).toBe(-32768);
    expect(view.getInt16(50, true)).toBe(32767);
  });

  it('gera ArrayBuffer e Blob a partir de objeto compativel com AudioBuffer', () => {
    const [l, r] = createSyntheticSineChannels(220, 0.05, 44100, 0.7);
    const bufferLike = {
      sampleRate: 44100,
      numberOfChannels: 2,
      length: l.length,
      getChannelData: (ch: number) => (ch === 0 ? l : r),
    };

    const wav = encodeWavFromAudioBuffer(bufferLike);
    expect(wav.byteLength).toBe(44 + l.length * 4);

    const blob = encodeWavBlob(bufferLike);
    expect(blob.type).toBe('audio/wav');
    expect(blob.size).toBe(wav.byteLength);
  });
});
