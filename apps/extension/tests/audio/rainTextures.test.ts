import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  RAIN_TEXTURES,
  computeNormalizationGainDb,
  computeNormalizationGainLinear,
  computeRainGain,
  getLoadedRainTexture,
  loadRainTexture,
  measureLoudnessAndPeak,
  measureLoudnessLufs,
  smoothMusicLoudness,
  setRainTextureUrlResolver,
} from '../../src/audio/rainTextures.js';

interface FsLike {
  existsSync(path: URL): boolean;
  statSync(path: URL): { size: number };
  readFileSync(path: URL, encoding: 'utf8'): string;
}
const publicFile = (path: string) => new URL(`../../public/${path}`, import.meta.url);

afterEach(() => {
  setRainTextureUrlResolver(null);
  vi.unstubAllGlobals();
});

describe('chuva gravada (Etapa 6.4)', () => {
  it('nivel 0,5 deixa a chuva 14 LU abaixo da musica; cada dobro soma 6 dB', () => {
    // chuva calma padronizada em -20 LUFS, musica a -16 LUFS -> chuva a -30 LUFS
    expect(20 * Math.log10(computeRainGain('rain', 0.5, -16))).toBeCloseTo(-10, 6);
    // tempestade padronizada em -24 LUFS -> mesmo lugar em relacao a musica
    expect(20 * Math.log10(computeRainGain('storm', 0.5, -16))).toBeCloseTo(-6, 6);
    expect(20 * Math.log10(computeRainGain('rain', 1, -16))).toBeCloseTo(-10 + 6.02, 2);
    expect(computeRainGain('rain', 0, -16)).toBe(0);
  });

  it('volume da musica fora da faixa e limitado (chuva nunca explode nem some)', () => {
    expect(computeRainGain('rain', 0.5, 5)).toBe(computeRainGain('rain', 0.5, -6));
    expect(computeRainGain('rain', 0.5, -90)).toBe(computeRainGain('rain', 0.5, -40));
    expect(computeRainGain('rain', 0.5, Number.NaN)).toBe(computeRainGain('rain', 0.5, -16));
    // pior caso (nivel 1, musica no maximo): ganho com teto, o pico do loop (0,7) nao estoura
    expect(computeRainGain('storm', 1, -6)).toBe(1);
  });

  it('media do volume: primeira medida vale direto, desce rapido e sobe devagar', () => {
    expect(smoothMusicLoudness(null, -30, 0.2)).toBe(-30);
    const up = smoothMusicLoudness(-30, -16, 0.2) - -30;
    const down = -16 - smoothMusicLoudness(-16, -30, 0.2);
    expect(up).toBeGreaterThan(0);
    expect(down).toBeGreaterThan(up * 2.5);
  });

  it('mede o volume percebido (LUFS) de um tom de 1 kHz', () => {
    const sampleRate = 48000;
    const tone = new Float32Array(sampleRate);
    for (let i = 0; i < tone.length; i++) tone[i] = 0.5 * Math.sin((2 * Math.PI * 997 * i) / sampleRate);
    // 2 canais de seno com pico 0,5 -> cerca de -6 LUFS
    expect(measureLoudnessLufs([tone, tone], sampleRate)).toBeCloseTo(-6, 0);
    expect(measureLoudnessLufs([new Float32Array(100)], sampleRate)).toBe(-40);
  });

  it('baixa o arquivo uma vez so e tenta de novo se falhar', async () => {
    const decoded = { duration: 1 } as AudioBuffer;
    const context = { decodeAudioData: vi.fn(async () => decoded) } as unknown as BaseAudioContext;
    let ok = false;
    const fetchMock = vi.fn(async () => ({ ok, status: ok ? 200 : 404, arrayBuffer: async () => new ArrayBuffer(4) }));
    vi.stubGlobal('fetch', fetchMock);
    setRainTextureUrlResolver((path) => `ext://${path}`);

    expect(await loadRainTexture(context, 'storm')).toBeNull();
    ok = true;
    const [a, b] = await Promise.all([loadRainTexture(context, 'storm'), loadRainTexture(context, 'storm')]);
    expect(a).toBe(decoded);
    expect(b).toBe(decoded);
    expect(getLoadedRainTexture('storm')).toBe(decoded);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(fetchMock).toHaveBeenLastCalledWith('ext://textures/rain-storm.ogg');
  });

  it('sem endereco da extensao (ex.: APK), a chuva so fica em silencio', async () => {
    setRainTextureUrlResolver(() => null);
    const context = { decodeAudioData: vi.fn() } as unknown as BaseAudioContext;
    expect(await loadRainTexture(context, 'rain')).toBeNull();
  });

  it('os loops CC0 existem, sao compactos e tem credito registrado', async () => {
    const { existsSync, statSync, readFileSync } = await vi.importActual<FsLike>('node:fs');
    for (const { path } of Object.values(RAIN_TEXTURES)) {
      const file = publicFile(path);
      expect(existsSync(file)).toBe(true);
      expect(statSync(file).size).toBeLessThan(400 * 1024);
    }
    const credits = readFileSync(publicFile('textures/CREDITOS.md'), 'utf8');
    for (const name of ['rain-calm.ogg', 'rain-storm.ogg', 'Ylmir', 'kindland', 'CC0']) {
      expect(credits).toContain(name);
    }
  });
});

describe('chuva no APK (Etapa 6.5)', () => {
  it('sem chrome.runtime, pega o loop pela ponte do app (base64)', async () => {
    const bytes = new Uint8Array([79, 103, 103, 83]); // "OggS"
    const base64 = btoa(String.fromCharCode(...bytes));
    const readTextureBase64 = vi.fn(() => base64);
    vi.stubGlobal('SlowCoreAndroid', { readTextureBase64 });
    setRainTextureUrlResolver(() => null);
    const decoded = { duration: 2 } as AudioBuffer;
    let received: ArrayBuffer | null = null;
    const context = {
      decodeAudioData: vi.fn(async (data: ArrayBuffer) => {
        received = data;
        return decoded;
      }),
    } as unknown as BaseAudioContext;

    expect(await loadRainTexture(context, 'rain')).toBe(decoded);
    expect(readTextureBase64).toHaveBeenCalledWith('rain-calm.ogg');
    expect(Array.from(new Uint8Array(received!))).toEqual([79, 103, 103, 83]);
  });

  it('app sem o arquivo (resposta vazia): chuva fica em silencio', async () => {
    vi.stubGlobal('SlowCoreAndroid', { readTextureBase64: () => '' });
    setRainTextureUrlResolver(() => null);
    const context = { decodeAudioData: vi.fn() } as unknown as BaseAudioContext;
    expect(await loadRainTexture(context, 'storm')).toBeNull();
    expect(context.decodeAudioData).not.toHaveBeenCalled();
  });
});

describe('mesmo volume em todas (-14 LUFS com descarte de silêncio, Etapa 14.2)', () => {
  it('descarta trechos em silêncio da média de LUFS (porta BS.1770)', () => {
    const sampleRate = 48000;
    const toneSamples = Math.round(sampleRate * 1.2);
    const toneBlock = new Float32Array(toneSamples);
    for (let i = 0; i < toneBlock.length; i++) {
      toneBlock[i] = 0.5 * Math.sin((2 * Math.PI * 997 * i) / sampleRate);
    }
    const pureLufs = measureLoudnessLufs([toneBlock, toneBlock], sampleRate);

    // 0,8 s de silêncio + 1,2 s de tom + 2,8 s de silêncio = 75% silêncio
    const withSilence = new Float32Array(Math.round(sampleRate * 4.8));
    withSilence.set(toneBlock, Math.round(sampleRate * 0.8));
    const gatedLufs = measureLoudnessLufs([withSilence, withSilence], sampleRate);

    expect(Math.abs(gatedLufs - pureLufs)).toBeLessThan(0.2);
  });

  it('calcula ganho para -14 LUFS respeitando teto de +6 dB e silêncio em 0 dB', () => {
    expect(computeNormalizationGainDb(-14)).toBe(0);
    expect(computeNormalizationGainDb(-8)).toBeCloseTo(-6, 4);
    // -26 LUFS precisaria de +12 dB -> limitado em +6 dB
    expect(computeNormalizationGainDb(-26)).toBe(6);
    expect(computeNormalizationGainDb(-40)).toBe(0);
    expect(computeNormalizationGainDb(null)).toBe(0);
    expect(computeNormalizationGainDb(Number.NaN)).toBe(0);

    expect(computeNormalizationGainLinear(-8, true)).toBeCloseTo(Math.pow(10, -6 / 20), 4);
    expect(computeNormalizationGainLinear(-26, true)).toBeCloseTo(Math.pow(10, 6 / 20), 4);
    expect(computeNormalizationGainLinear(-26, false)).toBe(1);
  });

  it('limita ganho positivo pelo headroom ate -1 dBFS e mede pico na mesma passada (B2)', () => {
    // Faixa dinamica (-20 LUFS) com transiente em 0.84 (~ -1.51 dBFS): boost maximo seguro ~ +0.51 dB
    const cappedDb = computeNormalizationGainDb(-20, 0.84);
    expect(cappedDb).toBeGreaterThan(0.45);
    expect(cappedDb).toBeLessThan(0.6);

    // Transiente ja no teto (pico 1.0 = 0 dBFS): nao aumenta (0 dB), evitando bombeamento no limiter
    expect(computeNormalizationGainDb(-18, 1.0)).toBe(0);
    expect(computeNormalizationGainLinear(-18, true, 1.0)).toBe(1);

    // Faixa baixa (-26 LUFS) com pico baixo (0.25 = -12 dBFS): libera os +6 dB completos
    expect(computeNormalizationGainDb(-26, 0.25)).toBe(6);

    // Faixa alta (-8 LUFS) com pico 0.98 continua recebendo corte negativo de -6 dB
    expect(computeNormalizationGainDb(-8, 0.98)).toBeCloseTo(-6, 4);

    // measureLoudnessAndPeak retorna exatamente o mesmo LUFS + pico real
    const sr = 48000;
    const ch = new Float32Array(sr);
    for (let i = 0; i < ch.length; i++) {
      ch[i] = 0.6 * Math.sin((2 * Math.PI * 997 * i) / sr);
    }
    ch[1234] = -0.92;
    const measured = measureLoudnessAndPeak([ch, ch], sr);
    expect(measured.peakLinear).toBeCloseTo(0.92, 5);
    expect(measured.lufs).toBeCloseTo(measureLoudnessLufs([ch, ch], sr), 6);
  });
});
