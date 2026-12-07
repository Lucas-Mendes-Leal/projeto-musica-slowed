import { describe, expect, it, vi } from 'vitest';
import {
  arrayBufferToBase64,
  getAndroidBridge,
  saveJsonWithFallback,
  saveWavWithFallback,
  type SlowCoreAndroidBridge,
} from '../../src/android/androidBridge.js';

describe('androidBridge', () => {
  it('converte ArrayBuffer vazio, curto e grande (>64 kB) para Base64 sem estourar pilha', () => {
    expect(arrayBufferToBase64(new ArrayBuffer(0))).toBe('');

    const small = new TextEncoder().encode('SlowCore').buffer;
    expect(arrayBufferToBase64(small)).toBe(btoa('SlowCore'));

    // 96 kB > limite padrao de argumentos de String.fromCharCode(...bytes)
    const largeBytes = new Uint8Array(96 * 1024);
    for (let i = 0; i < largeBytes.length; i += 1) {
      largeBytes[i] = i & 0xff;
    }
    const largeB64 = arrayBufferToBase64(largeBytes.buffer);
    const decoded = atob(largeB64);
    expect(decoded.length).toBe(largeBytes.length);
    expect(decoded.charCodeAt(0)).toBe(0);
    expect(decoded.charCodeAt(65535)).toBe(255);
  });

  it('usa SlowCoreAndroid quando disponivel e cai para navegador se ausente ou falhar', () => {
    expect(getAndroidBridge({})).toBeNull();

    const saveWavFile = vi.fn(() => true);
    const saveJsonFile = vi.fn(() => true);
    const bridge: SlowCoreAndroidBridge = { saveWavFile, saveJsonFile };
    expect(getAndroidBridge({ SlowCoreAndroid: bridge })).toBe(bridge);

    const browserWavFallback = vi.fn();
    const wavBytes = new Uint8Array([82, 73, 70, 70]).buffer;
    expect(saveWavWithFallback(wavBytes, 'faixa.wav', browserWavFallback, bridge)).toBe(
      'android',
    );
    expect(saveWavFile).toHaveBeenCalledWith(btoa('RIFF'), 'faixa.wav');
    expect(browserWavFallback).not.toHaveBeenCalled();

    // Bridge falhando ou ausente aciona fallback navegador
    const failingBridge: SlowCoreAndroidBridge = { saveWavFile: () => false };
    expect(
      saveWavWithFallback(wavBytes, 'faixa.wav', browserWavFallback, failingBridge),
    ).toBe('browser');
    expect(browserWavFallback).toHaveBeenCalledTimes(1);

    const browserJsonFallback = vi.fn();
    expect(
      saveJsonWithFallback('{"ok":true}', 'presets.json', browserJsonFallback, bridge),
    ).toBe('android');
    expect(saveJsonFile).toHaveBeenCalledWith('{"ok":true}', 'presets.json');
    expect(browserJsonFallback).not.toHaveBeenCalled();

    expect(
      saveJsonWithFallback('{"ok":true}', 'presets.json', browserJsonFallback, null),
    ).toBe('browser');
    expect(browserJsonFallback).toHaveBeenCalledTimes(1);
  });
});
