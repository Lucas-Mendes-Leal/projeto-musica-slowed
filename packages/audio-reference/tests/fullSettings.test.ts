/**
 * N4.8a: os ajustes exatos de cada gravação da referência da N1 (`web-full.json`), tirados do próprio
 * código do motor web (`computeGraphParameters`, `calculateRenderedFrameCount` e, para a chuva,
 * `measureLoudnessLufs` do sinal inteiro, como o `renderAudioOffline`). O motor C++ toca cada linha no PC
 * (`engine_tests --full`) e o Kotlin confere que o app monta os mesmos ajustes (`FullSettingsParityTest`).
 * Para regravar `reference/full-settings.tsv`: `npx vitest run tests/fullSettings.test.ts -u`.
 */
import { describe, expect, it } from 'vitest';
import {
  OFFICIAL_PRESETS,
  SPEED_PRESET_IDS,
  buildPresetCombinations,
  buildPresetPairCombinations,
  type AudioSettings,
} from '@slowcore/audio-presets';
import { computeGraphParameters } from '../../../apps/extension/src/audio/audioGraph';
import { measureLoudnessLufs } from '../../../apps/extension/src/audio/rainTextures';
import { calculateRenderedFrameCount } from '../../../apps/extension/src/audio/renderedDuration';
import { TEST_SIGNAL_IDS, generateSignal, type TestSignalId } from '../src/signals';
import fullReference from '../reference/web-full.json';

const reference = fullReference.renders as unknown as Record<string, { frames: number }>;

interface Job {
  readonly key: string;
  readonly signal: TestSignalId;
  readonly rate: number;
  readonly settings: AudioSettings;
  /** O que o app escolhe: preset (velocidade, Normal ou ambiente sozinho) e até 2 ambientes. */
  readonly presetId: string;
  readonly ambiences: readonly string[];
  /** A gravação tem WAV (conjunto core) ou só o resumo (misturas de 2 ambientes). */
  readonly hasWav: boolean;
}

/** Os mesmos trabalhos de `scripts/render-web-reference.mjs` (conjuntos core e full). */
function buildJobs(): Job[] {
  const jobs: Job[] = [];
  for (const p of OFFICIAL_PRESETS) {
    for (const sig of TEST_SIGNAL_IDS) jobs.push({ key: `44100/${p.id}/${sig}`, signal: sig, rate: 44100, settings: p.settings, presetId: p.id, ambiences: [], hasWav: true });
  }
  for (const id of ['normal', ...SPEED_PRESET_IDS]) {
    const p = OFFICIAL_PRESETS.find((x) => x.id === id)!;
    for (const sig of TEST_SIGNAL_IDS) jobs.push({ key: `48000/${id}/${sig}`, signal: sig, rate: 48000, settings: p.settings, presetId: id, ambiences: [], hasWav: true });
  }
  for (const c of buildPresetCombinations()) {
    if (c.speedId === 'normal' || !c.ambienceId) continue;
    for (const sig of ['music', 'music-hot', 'impulse'] as const) {
      jobs.push({ key: `44100/${c.speedId}+${c.ambienceId}/${sig}`, signal: sig, rate: 44100, settings: c.settings, presetId: c.speedId, ambiences: [c.ambienceId], hasWav: true });
    }
  }
  for (const c of buildPresetPairCombinations()) {
    for (const sig of ['music', 'music-hot'] as const) {
      jobs.push({
        key: `44100/${c.speedId}+${c.ambienceId}+${c.secondAmbienceId}/${sig}`,
        signal: sig,
        rate: 44100,
        settings: c.settings,
        presetId: c.speedId,
        ambiences: [c.ambienceId, c.secondAmbienceId],
        hasWav: false,
      });
    }
  }
  return jobs;
}

const COLUMNS = [
  'key', 'signal', 'rate', 'frames', 'wav', 'preset', 'ambiences', 'bypass', 'speed', 'cents', 'highPassHz', 'lowPassHz',
  'bassDb', 'midDb', 'trebleDb', 'saturation', 'room', 'wet', 'pan8d', 'pan8dRateHz', 'wow', 'hiss', 'rain', 'storm', 'musicLufs',
] as const;

const n = (x: number): string => (Object.is(x, -0) ? '0' : String(x));

const signals = new Map<string, ReturnType<typeof generateSignal>>();
function signalOf(id: TestSignalId, rate: number) {
  const k = `${rate}/${id}`;
  if (!signals.has(k)) signals.set(k, generateSignal(id, rate));
  return signals.get(k)!;
}

let table: string | null = null;
function buildTable(): string {
  if (table) return table;
  const loudness = new Map<string, number>();
  const lines = [COLUMNS.join('\t')];
  for (const job of buildJobs()) {
    const p = computeGraphParameters(job.settings);
    const s = p.settings;
    const signal = signalOf(job.signal, job.rate);
    const { frameCount } = calculateRenderedFrameCount(signal.channels[0].length, job.rate, job.settings, job.rate);
    const wantsRain = p.rainLevel > 0 || p.stormLevel > 0;
    let lufs = Number.NaN;
    if (wantsRain) {
      const id = `${job.rate}/${job.signal}`;
      if (!loudness.has(id)) loudness.set(id, measureLoudnessLufs(signal.channels, job.rate));
      lufs = loudness.get(id)!;
    }
    lines.push([
      job.key, job.signal, job.rate, frameCount, job.hasWav ? 1 : 0, job.presetId, job.ambiences.join('+') || '-',
      p.isBypassed ? 1 : 0, n(p.playbackRate), n(p.detuneCents), n(s.highPassHz), n(s.lowPassHz),
      n(s.bassBoostDb), n(s.midGainDb), n(s.trebleGainDb), n(s.saturation), s.reverbRoom, n(s.reverbWet),
      s.pan8dEnabled ? 1 : 0, n(s.pan8dRateHz), n(p.wowFlutter), n(s.tapeHiss ?? 0), n(p.rainLevel), n(p.stormLevel),
      Number.isFinite(lufs) ? n(lufs) : '-',
    ].join('\t'));
  }
  table = lines.join('\n') + '\n';
  return table;
}

describe('ajustes de cada gravação da referência (N4.8a)', () => {
  it('cobre exatamente as gravações de web-full.json', () => {
    const keys = buildJobs().map((j) => j.key);
    expect(new Set(keys).size).toBe(keys.length);
    expect([...keys].sort()).toEqual(Object.keys(reference).sort());
  });

  it('tamanho de cada gravação igual ao da referência', () => {
    const rows = buildTable().trim().split('\n').slice(1).map((l) => l.split('\t'));
    for (const [key = '', , , frames] of rows) expect(Number(frames), key).toBe(reference[key]?.frames);
  });

  it('a tabela é a mesma guardada no Git', async () => {
    await expect(buildTable()).toMatchFileSnapshot('../reference/full-settings.tsv');
  }, 120_000);
});
