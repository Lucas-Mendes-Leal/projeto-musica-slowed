/**
 * N4.10a: o ritmo (BPM) e o timbre que o app antigo acha (`estimateBpmFromChannels` e
 * `analyzeSpectralProfileFromChannels` de apps/extension/src/audio/bpmEstimator.ts) para o app nativo
 * conferir (`TrackRhythmParityTest` e `TrackAnalysisDeviceTest` em apps/android/core/audio). Este teste
 * refaz as contas com o código real e compara com `reference/analysis-web.json` (para regravar:
 * `npx vitest run tests/analysisReference.test.ts -u`).
 *
 * Os sinais de `signals` são somas de camadas simples, para o Kotlin gerar as mesmas amostras. Os de
 * `files` são os sinais de teste do pacote em PCM 16 bits, os mesmos arquivos que vão para o celular.
 */
import { describe, expect, it } from 'vitest';
import {
  adjustBpmHalfDouble,
  analyzeSpectralProfileFromChannels,
  estimateBpmFromChannels,
} from '../../../apps/extension/src/audio/bpmEstimator';
import { TEST_SIGNAL_IDS, generateSignal, quantizeToInt16 } from '../src/index';

type Layer =
  /** Batidas: um seno que morre (`amp · sin(2π·hz·t) · e^(−t/decay)`) a cada `every` tempos, a partir do tempo `offset`. */
  | { readonly type: 'hits'; readonly bpm: number; readonly every: number; readonly offset: number; readonly hz: number; readonly amp: number; readonly decay: number; readonly seconds: number; readonly from: number; readonly to: number }
  | { readonly type: 'sine'; readonly hz: number; readonly amp: number }
  | { readonly type: 'noise'; readonly amp: number; readonly seed: number };

interface SignalCase {
  readonly id: string;
  readonly rate: number;
  /** Taxa em que o app antigo analisa (ele converte tudo para a do aparelho). */
  readonly webRate: number;
  readonly channels: number;
  readonly seconds: number;
  readonly layers: readonly Layer[];
}

type Hits = Extract<Layer, { type: 'hits' }>;
const hits = (bpm: number, hz: number, amp: number, decay: number, o: Partial<Hits> = {}): Hits => ({
  type: 'hits', bpm, every: 1, offset: 0, hz, amp, decay, seconds: 0.08, from: 0, to: 1e6, ...o,
});
const beat = (bpm: number, o: Partial<Hits> = {}): Layer[] => [hits(bpm, 65, 0.6, 0.035, o), hits(bpm, 320, 0.2, 0.008, o)];
const signal = (id: string, seconds: number, layers: readonly Layer[], o: Partial<SignalCase> = {}): SignalCase => ({
  id, rate: 44100, webRate: 44100, channels: 2, seconds, layers, ...o,
});

const CASES: readonly SignalCase[] = [
  ...[64, 80, 100, 120, 145, 172, 190].map((bpm) => signal(`batida-${bpm}`, 12, beat(bpm))),
  signal('batida-120-48k-mono', 12, beat(120), { rate: 48000, webRate: 48000, channels: 1 }),
  signal('balada-72', 12, [...beat(72), hits(72, 65, 0.15, 0.035, { offset: 0.5 }), hits(72, 320, 0.05, 0.008, { offset: 0.5 })]),
  signal('acustica-104', 12, [hits(104, 500, 0.5, 0.018, { seconds: 0.06 }), hits(104, 1400, 0.35, 0.012, { seconds: 0.06 })]),
  signal('bumbo-e-caixa-116', 12, [hits(116, 62, 0.8, 0.03, { every: 2 }), hits(116, 900, 0.7, 0.015, { every: 2, offset: 1 })]),
  signal('batida-com-ruido-96', 14, [...beat(96), { type: 'noise', amp: 0.15, seed: 5 }]),
  signal('batida-com-acorde-130', 14, [...beat(130), { type: 'sine', hz: 220, amp: 0.1 }, { type: 'sine', hz: 6200, amp: 0.05 }]),
  // mais de 30 s: a introdução (10 %) fica de fora; mais de 50 s: só 45 s entram na conta
  signal('introducao-diferente', 40, [...beat(150, { to: 4 }), ...beat(90, { from: 4 })], { rate: 22050, webRate: 22050 }),
  signal('so-45-segundos', 100, [...beat(84, { to: 10 }), ...beat(110, { from: 10, to: 55 }), ...beat(160, { from: 55 })], { rate: 22050, webRate: 22050 }),
  // arquivos em outra taxa, que o app antigo ouve em 48 kHz
  signal('batida-100-44k', 12, beat(100), { webRate: 48000 }),
  signal('batida-150-32k', 12, beat(150), { rate: 32000, webRate: 48000 }),
  signal('acorde-e-batida-44k', 14, [...beat(93), { type: 'sine', hz: 87.3071, amp: 0.12 }, { type: 'sine', hz: 340, amp: 0.1 }, { type: 'sine', hz: 6200, amp: 0.08 }], { webRate: 48000 }),
  signal('subgrave-no-limite-44k', 40, [{ type: 'sine', hz: 85, amp: 0.4 }, { type: 'sine', hz: 440, amp: 0.2 }], { webRate: 48000 }),
  signal('acorde-96k', 4, [{ type: 'sine', hz: 85, amp: 0.2 }, { type: 'sine', hz: 250, amp: 0.2 }, { type: 'sine', hz: 8000, amp: 0.1 }], { rate: 96000, webRate: 48000 }),
  signal('subgrave', 3, [{ type: 'sine', hz: 55, amp: 0.55 }, { type: 'sine', hz: 440, amp: 0.08 }]),
  signal('embolado', 3, [{ type: 'sine', hz: 220, amp: 0.4 }, { type: 'sine', hz: 1000, amp: 0.3 }]),
  signal('sibilante', 3, [{ type: 'sine', hz: 6200, amp: 0.35 }, { type: 'sine', hz: 1000, amp: 0.25 }]),
  signal('ruido', 8, [{ type: 'noise', amp: 0.3, seed: 7 }]),
  signal('silencio', 5, []),
  signal('quase-silencio', 5, [{ type: 'sine', hz: 440, amp: 0.00005 }]),
  signal('curto-1s', 1, beat(120)),
  signal('curtissimo', 0.04, [{ type: 'sine', hz: 440, amp: 0.5 }]),
];

/** As amostras de um canal, como o Kotlin gera (soma das camadas em double, guardada em float). */
function renderChannel(c: SignalCase, channel: number, rate: number): Float32Array {
  const n = Math.round(c.seconds * rate);
  const sum = new Float64Array(n);
  for (const l of c.layers) {
    if (l.type === 'sine') {
      for (let i = 0; i < n; i++) sum[i]! += l.amp * Math.sin((2 * Math.PI * l.hz * i) / rate);
    } else if (l.type === 'noise') {
      let s = (l.seed + channel * 1000) >>> 0;
      for (let i = 0; i < n; i++) {
        s = (s * 1664525 + 1013904223) % 4294967296;
        sum[i]! += l.amp * ((s / 4294967296) * 2 - 1);
      }
    } else {
      const length = Math.round(l.seconds * rate);
      for (let k = 0; ; k++) {
        const at = ((l.offset + k * l.every) * 60) / l.bpm;
        const start = Math.round(at * rate);
        if (start >= n || at >= l.to) break;
        if (at < l.from) continue;
        for (let j = 0; j < length && start + j < n; j++) {
          const t = j / rate;
          sum[start + j]! += l.amp * Math.sin(2 * Math.PI * l.hz * t) * Math.exp(-t / l.decay);
        }
      }
    }
  }
  return Float32Array.from(sum);
}

function analyze(channels: readonly Float32Array[], rate: number) {
  return { ...estimateBpmFromChannels(channels, rate), timbre: analyzeSpectralProfileFromChannels(channels, rate) };
}

function compute() {
  return {
    description:
      'N4.10a: ritmo e timbre achados pelo app antigo (bpmEstimator.ts) em sinais descritos por regras e nos sinais de teste em PCM 16 bits. Gerado por tests/analysisReference.test.ts (vitest -u).',
    signals: CASES.map((c) => ({
      ...c,
      web: analyze(Array.from({ length: c.channels }, (_, ch) => renderChannel(c, ch, c.webRate)), c.webRate),
    })),
    files: [44100, 48000].flatMap((rate) =>
      TEST_SIGNAL_IDS.map((id) => ({
        id,
        rate,
        web: analyze(generateSignal(id, rate).channels.map((ch) => ch.map((x) => quantizeToInt16(x) / 32768)), rate),
      })),
    ),
    halfDouble: [40, 50, 64, 77, 97, 120, 121, 160, 240].map((bpm) => ({
      bpm,
      half: adjustBpmHalfDouble(bpm, 0.5),
      double: adjustBpmHalfDouble(bpm, 2),
    })),
  };
}

describe('referência do ritmo e do timbre (N4.10a)', () => {
  const reference = compute();

  it('o arquivo de referência bate com o código do app antigo', async () => {
    await expect(`${JSON.stringify(reference, null, 2)}\n`).toMatchFileSnapshot('../reference/analysis-web.json');
  });

  it('os sinais cobrem o que a conta decide', () => {
    const bpm = (id: string) => reference.signals.find((s) => s.id === id)!.web.bpm;
    for (const want of [80, 100, 120, 145, 172]) expect(Math.abs(bpm(`batida-${want}`)! - want)).toBeLessThanOrEqual(3);
    expect(Math.abs(bpm('introducao-diferente')! - 90)).toBeLessThanOrEqual(3);
    expect(Math.abs(bpm('so-45-segundos')! - 110)).toBeLessThanOrEqual(3);
    expect(bpm('silencio')).toBeNull();
    expect(bpm('curto-1s')).toBeNull();
    const timbre = (id: string) => reference.signals.find((s) => s.id === id)!.web.timbre;
    expect(timbre('subgrave')!.subBassPct).toBeGreaterThan(70);
    expect(timbre('sibilante')!.sibilancePct).toBeGreaterThan(40);
    expect(timbre('embolado')!.muddinessPct).toBeGreaterThan(40);
    expect(timbre('curtissimo')).toBeNull();
  });
});
