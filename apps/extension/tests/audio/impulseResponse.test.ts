import { describe, expect, it, vi } from 'vitest';
import {
  IMPULSE_RESPONSE_PROFILES,
  clearImpulseResponseCache,
  createImpulseResponseBuffer,
  generateImpulseResponseChannels,
  getReverbTailSeconds,
} from '../../src/audio/impulseResponse.js';

function rms(data: Float32Array, start: number, end: number): number {
  let sum = 0;
  const count = Math.max(1, end - start);
  for (let i = start; i < end; i++) {
    const v = data[i] ?? 0;
    sum += v * v;
  }
  return Math.sqrt(sum / count);
}

describe('impulseResponse', () => {
  it('possui os 4 perfis ativos com duracoes crescentes room < hall < cathedral', () => {
    expect(IMPULSE_RESPONSE_PROFILES.room.durationSeconds).toBeLessThan(
      IMPULSE_RESPONSE_PROFILES.hall.durationSeconds,
    );
    expect(IMPULSE_RESPONSE_PROFILES.hall.durationSeconds).toBeLessThan(
      IMPULSE_RESPONSE_PROFILES.cathedral.durationSeconds,
    );
    expect(IMPULSE_RESPONSE_PROFILES.dream.durationSeconds).toBeGreaterThan(0);

    expect(getReverbTailSeconds('none')).toBe(0);
    expect(getReverbTailSeconds('room')).toBe(1.1);
    expect(getReverbTailSeconds('hall')).toBe(2.4);
    expect(getReverbTailSeconds('cathedral')).toBe(3.8);
    expect(getReverbTailSeconds('dream')).toBe(3.2);
  });

  it('gera canais estereo deterministicos com pre-delay silencioso, decaimento e pico <= 0.5', () => {
    const sampleRate = 44100;
    const [leftA, rightA] = generateImpulseResponseChannels('hall', sampleRate, 12345);
    const [leftB, rightB] = generateImpulseResponseChannels('hall', sampleRate, 12345);

    const expectedLen = Math.round(IMPULSE_RESPONSE_PROFILES.hall.durationSeconds * sampleRate);
    expect(leftA.length).toBe(expectedLen);
    expect(rightA.length).toBe(expectedLen);
    expect(leftA).toEqual(leftB);
    expect(rightA).toEqual(rightB);

    const preDelaySamples = Math.round(
      IMPULSE_RESPONSE_PROFILES.hall.preDelaySeconds * sampleRate,
    );
    for (let i = 0; i < preDelaySamples; i++) {
      expect(leftA[i]).toBe(0);
      expect(rightA[i]).toBe(0);
    }

    let maxPeak = 0;
    let diffCount = 0;
    for (let i = 0; i < expectedLen; i++) {
      const l = leftA[i] ?? 0;
      const r = rightA[i] ?? 0;
      maxPeak = Math.max(maxPeak, Math.abs(l), Math.abs(r));
      if (Math.abs(l - r) > 1e-6) {
        diffCount++;
      }
    }

    expect(maxPeak).toBeGreaterThan(0.49);
    expect(maxPeak).toBeLessThanOrEqual(0.50001);
    expect(diffCount).toBeGreaterThan(expectedLen / 2);

    const earlyEnergy = rms(leftA, preDelaySamples, preDelaySamples + 4000);
    const lateEnergy = rms(leftA, expectedLen - 4000, expectedLen);
    expect(earlyEnergy).toBeGreaterThan(lateEnergy * 5);
  });

  it('cria AudioBuffer estereo a partir de contexto compativel', () => {
    const channels = [new Float32Array(0), new Float32Array(0)];
    const mockContext = {
      sampleRate: 48000,
      createBuffer: (numChannels: number, length: number, sampleRate: number) => {
        expect(numChannels).toBe(2);
        expect(sampleRate).toBe(48000);
        channels[0] = new Float32Array(length);
        channels[1] = new Float32Array(length);
        return {
          sampleRate,
          numberOfChannels: numChannels,
          length,
          duration: length / sampleRate,
          getChannelData: (ch: number) => channels[ch]!,
        } as unknown as AudioBuffer;
      },
    };

    const buffer = createImpulseResponseBuffer(mockContext, 'room');
    expect(buffer.length).toBe(Math.round(1.1 * 48000));
    expect(channels[0]!.length).toBe(buffer.length);
  });

  it('lanca RangeError para sampleRate invalido', () => {
    expect(() => generateImpulseResponseChannels('room', 0)).toThrow(RangeError);
    expect(() => generateImpulseResponseChannels('room', -44100)).toThrow(RangeError);
    expect(() => generateImpulseResponseChannels('room', Number.NaN)).toThrow(RangeError);
  });

  it('reaproveita AudioBuffer em WeakMap por contexto e isola contextos distintos', () => {
    clearImpulseResponseCache();
    const makeCtx = (sr: number) => {
      const createBuffer = vi.fn((ch: number, len: number, rate: number) => {
        const data = [new Float32Array(len), new Float32Array(len)];
        return {
          sampleRate: rate,
          numberOfChannels: ch,
          length: len,
          duration: len / rate,
          getChannelData: (c: number) => data[c]!,
        } as unknown as AudioBuffer;
      });
      return { sampleRate: sr, createBuffer };
    };

    const ctx1 = makeCtx(44100);
    const ctx2 = makeCtx(44100);

    const a1 = createImpulseResponseBuffer(ctx1, 'cathedral');
    const a2 = createImpulseResponseBuffer(ctx1, 'cathedral');
    const a3 = createImpulseResponseBuffer(ctx1, 'cathedral');
    expect(a1).toBe(a2);
    expect(a2).toBe(a3);
    expect(ctx1.createBuffer).toHaveBeenCalledTimes(1);

    const b1 = createImpulseResponseBuffer(ctx2, 'cathedral');
    expect(b1).not.toBe(a1);
    expect(ctx2.createBuffer).toHaveBeenCalledTimes(1);
    expect(b1.getChannelData(0)).toEqual(a1.getChannelData(0));

    // Outro quarto no mesmo ctx1 gera entrada separada no mapa do contexto
    const roomBuf = createImpulseResponseBuffer(ctx1, 'room');
    expect(roomBuf).not.toBe(a1);
    expect(ctx1.createBuffer).toHaveBeenCalledTimes(2);
  });
});
