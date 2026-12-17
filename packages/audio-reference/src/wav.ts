import type { StereoChannels } from './signals.js';

/**
 * WAV estéreo em float de 32 bits (formato 3): guarda as amostras exatas, sem arredondar
 * para 16 bits, e aceita valores acima de 1 (o "music-hot").
 */
export function encodeWavFloat32(channels: StereoChannels, sampleRate: number): Uint8Array {
  const [l, r] = channels;
  const frames = l.length;
  const dataBytes = frames * 2 * 4;
  const buf = new ArrayBuffer(44 + dataBytes);
  const v = new DataView(buf);
  const text = (at: number, s: string) => {
    for (let i = 0; i < s.length; i++) v.setUint8(at + i, s.charCodeAt(i));
  };
  text(0, 'RIFF');
  v.setUint32(4, 36 + dataBytes, true);
  text(8, 'WAVE');
  text(12, 'fmt ');
  v.setUint32(16, 16, true);
  v.setUint16(20, 3, true); // float IEEE
  v.setUint16(22, 2, true);
  v.setUint32(24, sampleRate, true);
  v.setUint32(28, sampleRate * 8, true);
  v.setUint16(32, 8, true);
  v.setUint16(34, 32, true);
  text(36, 'data');
  v.setUint32(40, dataBytes, true);
  let o = 44;
  for (let i = 0; i < frames; i++) {
    v.setFloat32(o, l[i] ?? 0, true);
    v.setFloat32(o + 4, r[i] ?? 0, true);
    o += 8;
  }
  return new Uint8Array(buf);
}

/** Lê de volta um WAV estéreo float 32 gerado por `encodeWavFloat32`. */
export function decodeWavFloat32(bytes: Uint8Array): { sampleRate: number; channels: StereoChannels } {
  const v = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const tag = (at: number) => String.fromCharCode(...bytes.subarray(at, at + 4));
  if (tag(0) !== 'RIFF' || tag(8) !== 'WAVE' || v.getUint16(20, true) !== 3 || v.getUint16(22, true) !== 2) {
    throw new Error('WAV não é estéreo float 32');
  }
  const sampleRate = v.getUint32(24, true);
  const frames = v.getUint32(40, true) / 8;
  const l = new Float32Array(frames);
  const r = new Float32Array(frames);
  let o = 44;
  for (let i = 0; i < frames; i++) {
    l[i] = v.getFloat32(o, true);
    r[i] = v.getFloat32(o + 4, true);
    o += 8;
  }
  return { sampleRate, channels: [l, r] };
}

/**
 * float → 16 bits do mesmo jeito que o motor nativo (`toInt16` em `engine.cpp`): multiplica por
 * 32768, arredonda para o mais próximo (empate vai para o par) e trava em −32768…32767.
 */
export function quantizeToInt16(x: number): number {
  const y = x * 32768;
  let r = Math.round(y);
  if (r - y === 0.5 && r % 2 !== 0) r -= 1; // empate: para o par, como o nearbyint do C++
  return Math.max(-32768, Math.min(32767, r));
}

/**
 * WAV estéreo PCM 16 bits (formato 1): é o que o app nativo recebe do decodificador. Serve para os
 * testes "sem efeito = original" do motor (N4.1b), no PC e no celular. O "music-hot" é travado.
 */
export function encodeWavPcm16(channels: StereoChannels, sampleRate: number): Uint8Array {
  const [l, r] = channels;
  const frames = l.length;
  const dataBytes = frames * 2 * 2;
  const buf = new ArrayBuffer(44 + dataBytes);
  const v = new DataView(buf);
  const text = (at: number, s: string) => {
    for (let i = 0; i < s.length; i++) v.setUint8(at + i, s.charCodeAt(i));
  };
  text(0, 'RIFF');
  v.setUint32(4, 36 + dataBytes, true);
  text(8, 'WAVE');
  text(12, 'fmt ');
  v.setUint32(16, 16, true);
  v.setUint16(20, 1, true); // PCM inteiro
  v.setUint16(22, 2, true);
  v.setUint32(24, sampleRate, true);
  v.setUint32(28, sampleRate * 4, true);
  v.setUint16(32, 4, true);
  v.setUint16(34, 16, true);
  text(36, 'data');
  v.setUint32(40, dataBytes, true);
  let o = 44;
  for (let i = 0; i < frames; i++) {
    v.setInt16(o, quantizeToInt16(l[i] ?? 0), true);
    v.setInt16(o + 2, quantizeToInt16(r[i] ?? 0), true);
    o += 4;
  }
  return new Uint8Array(buf);
}
