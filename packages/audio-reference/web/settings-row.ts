import type { AudioGraphParameters } from '../../../apps/extension/src/audio/audioGraph';

/** As colunas de `reference/full-settings.tsv`, que o `engine_tests` lê para tocar no motor nativo. */
export const SETTINGS_COLUMNS = [
  'key', 'signal', 'rate', 'frames', 'wav', 'preset', 'ambiences', 'bypass', 'speed', 'cents', 'highPassHz', 'lowPassHz',
  'bassDb', 'midDb', 'trebleDb', 'saturation', 'room', 'wet', 'pan8d', 'pan8dRateHz', 'wow', 'hiss', 'rain', 'storm', 'musicLufs',
] as const;

const n = (x: number): string => (Object.is(x, -0) ? '0' : String(x));

export interface SettingsJob {
  readonly key: string;
  readonly signal: string;
  readonly rate: number;
  readonly frames: number;
  readonly hasWav: boolean;
  readonly presetId: string;
  readonly ambiences: readonly string[];
}

/** Uma linha da tabela: os ajustes que o motor web monta (`computeGraphParameters`), para o nativo tocar igual. */
export function settingsRow(job: SettingsJob, p: AudioGraphParameters, musicLufs: number): string {
  const s = p.settings;
  return [
    job.key, job.signal, job.rate, job.frames, job.hasWav ? 1 : 0, job.presetId, job.ambiences.join('+') || '-',
    p.isBypassed ? 1 : 0, n(p.playbackRate), n(p.detuneCents), n(s.highPassHz), n(s.lowPassHz),
    n(s.bassBoostDb), n(s.midGainDb), n(s.trebleGainDb), n(s.saturation), s.reverbRoom, n(s.reverbWet),
    s.pan8dEnabled ? 1 : 0, n(s.pan8dRateHz), n(p.wowFlutter), n(s.tapeHiss ?? 0), n(p.rainLevel), n(p.stormLevel),
    Number.isFinite(musicLufs) ? n(musicLufs) : '-',
  ].join('\t');
}
