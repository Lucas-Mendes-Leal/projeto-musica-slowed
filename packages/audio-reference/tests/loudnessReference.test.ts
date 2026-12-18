/**
 * N4.7b: valores do "mesmo volume" do app antigo (`measureLoudnessAndPeak` e
 * `computeNormalizationGainDb` de apps/extension/src/audio/rainTextures.ts) para o app nativo conferir
 * (`TrackLoudnessParityTest` em apps/android/core/audio). Este teste refaz as contas com o código real
 * e compara com `reference/loudness-web.json` (para regravar: `npx vitest run tests/loudnessReference.test.ts -u`).
 *
 * Os sinais são descritos por regras simples (seno com Math.sin, ruído de um sorteio de 32 bits,
 * silêncio), para o Kotlin gerar exatamente as mesmas amostras em float.
 */
import { describe, expect, it } from 'vitest';
import {
  computeNormalizationGainDb,
  measureLoudnessAndPeak,
} from '../../../apps/extension/src/audio/rainTextures';

type Part =
  | { readonly type: 'sine'; readonly hz: number; readonly amp: number; readonly seconds: number }
  | { readonly type: 'noise'; readonly amp: number; readonly seconds: number; readonly seed: number }
  | { readonly type: 'silence'; readonly seconds: number };

interface SignalCase {
  readonly id: string;
  readonly rate: number;
  readonly channels: number;
  readonly parts: readonly Part[];
  /** Taxa em que o app antigo mede este sinal (ele converte tudo para a taxa do aparelho, 48 kHz). */
  readonly webRate: number;
  /** Diferença aceita em LUFS (0 = a mesma conta; maior quando o nativo mede noutra taxa). */
  readonly toleranceLu: number;
}

const CASES: readonly SignalCase[] = [
  { id: 'seno-997-estereo', rate: 48000, channels: 2, parts: [{ type: 'sine', hz: 997, amp: 0.5, seconds: 3 }], webRate: 48000, toleranceLu: 1e-6 },
  { id: 'seno-997-mono-cheio', rate: 48000, channels: 1, parts: [{ type: 'sine', hz: 997, amp: 1, seconds: 2 }], webRate: 48000, toleranceLu: 1e-6 },
  { id: 'ruido', rate: 48000, channels: 2, parts: [{ type: 'noise', amp: 0.3, seconds: 4.1, seed: 7 }], webRate: 48000, toleranceLu: 1e-6 },
  {
    id: 'com-pausas',
    rate: 48000,
    channels: 2,
    parts: [
      { type: 'sine', hz: 440, amp: 0.8, seconds: 1 },
      { type: 'silence', seconds: 2 },
      { type: 'sine', hz: 220, amp: 0.05, seconds: 2 },
      { type: 'noise', amp: 0.001, seconds: 1.3, seed: 11 },
    ],
    webRate: 48000,
    toleranceLu: 1e-6,
  },
  { id: 'grave-e-agudo', rate: 48000, channels: 2, parts: [{ type: 'sine', hz: 40, amp: 0.6, seconds: 1.5 }, { type: 'sine', hz: 9000, amp: 0.2, seconds: 1.5 }], webRate: 48000, toleranceLu: 1e-6 },
  { id: 'curto', rate: 48000, channels: 1, parts: [{ type: 'sine', hz: 1000, amp: 0.25, seconds: 0.25 }], webRate: 48000, toleranceLu: 1e-6 },
  { id: 'silencio', rate: 48000, channels: 2, parts: [{ type: 'silence', seconds: 1 }], webRate: 48000, toleranceLu: 1e-6 },
  { id: 'baixo-demais', rate: 48000, channels: 2, parts: [{ type: 'sine', hz: 1000, amp: 0.005, seconds: 2 }], webRate: 48000, toleranceLu: 1e-6 },
  // em 44,1 kHz o nativo mede com os coeficientes da taxa do arquivo; o app antigo ouve o mesmo som em 48 kHz
  { id: 'seno-997-44k', rate: 44100, channels: 2, parts: [{ type: 'sine', hz: 997, amp: 0.5, seconds: 3 }], webRate: 48000, toleranceLu: 0.01 },
  {
    id: 'com-pausas-44k',
    rate: 44100,
    channels: 2,
    parts: [
      { type: 'sine', hz: 440, amp: 0.8, seconds: 1 },
      { type: 'silence', seconds: 2 },
      { type: 'sine', hz: 220, amp: 0.05, seconds: 2 },
    ],
    webRate: 48000,
    toleranceLu: 0.02,
  },
  { id: 'grave-e-agudo-44k', rate: 44100, channels: 2, parts: [{ type: 'sine', hz: 40, amp: 0.6, seconds: 1.5 }, { type: 'sine', hz: 9000, amp: 0.2, seconds: 1.5 }], webRate: 48000, toleranceLu: 0.02 },
];

const GAIN_LUFS: readonly (number | null)[] = [null, -60, -40, -39.5, -39.4, -30, -20, -16, -14, -13.9, -10, -5, 0, 3];
const GAIN_PEAKS: readonly (number | null)[] = [null, 0, 0.05, 0.3, 0.5, 0.8, 0.891, 0.95, 1, 1.5];

/** As amostras de um canal, como o Kotlin gera (StrictMath.sin e o mesmo sorteio). */
function renderChannel(c: SignalCase, channel: number, rate: number): Float32Array {
  const total = c.parts.reduce((n, p) => n + Math.round(p.seconds * rate), 0);
  const out = new Float32Array(total);
  let at = 0;
  for (const p of c.parts) {
    const n = Math.round(p.seconds * rate);
    if (p.type === 'sine') {
      for (let i = 0; i < n; i++) out[at + i] = p.amp * Math.sin((2 * Math.PI * p.hz * i) / rate);
    } else if (p.type === 'noise') {
      let s = (p.seed + channel * 1000) >>> 0;
      for (let i = 0; i < n; i++) {
        s = (s * 1664525 + 1013904223) % 4294967296;
        out[at + i] = p.amp * ((s / 4294967296) * 2 - 1);
      }
    }
    at += n;
  }
  return out;
}

function compute() {
  const signals = CASES.map((c) => {
    const channels = Array.from({ length: c.channels }, (_, ch) => renderChannel(c, ch, c.webRate));
    const { lufs, peakLinear } = measureLoudnessAndPeak(channels, c.webRate);
    return { ...c, webLufs: lufs, webPeak: peakLinear, webGainDb: computeNormalizationGainDb(lufs, peakLinear) };
  });
  const gains = GAIN_LUFS.flatMap((lufs) => GAIN_PEAKS.map((peak) => ({ lufs, peak, gainDb: computeNormalizationGainDb(lufs, peak) })));
  return {
    description:
      'N4.7b: "mesmo volume" do app antigo (measureLoudnessAndPeak e computeNormalizationGainDb de rainTextures.ts) em sinais descritos por regras. Gerado por tests/loudnessReference.test.ts (vitest -u).',
    signals,
    gains,
  };
}

describe('referência do "mesmo volume" (N4.7b)', () => {
  it('o arquivo de referência bate com o código do app antigo', async () => {
    await expect(`${JSON.stringify(compute(), null, 2)}\n`).toMatchFileSnapshot('../reference/loudness-web.json');
  });

  it('um seno de 997 Hz cheio num canal dá −3,01 LUFS, como na BS.1770', () => {
    const s = compute().signals.find((x) => x.id === 'seno-997-mono-cheio')!;
    expect(s.webLufs).toBeCloseTo(-3.01, 1);
  });
});
