/**
 * N5.1c: ondas e toques do app antigo para o app nativo conferir (`TrackWaveformParityTest` e `WaveformTouchTest`
 * em apps/android). O teste refaz tudo com o código real e compara com
 * `packages/audio-reference/reference/waveform.json` (para regravar: `npx vitest run waveformReference -u`).
 * Os sinais saem de um gerador repetido nos dois lados; só o tamanho e a semente ficam no arquivo.
 */
import { expect, it } from 'vitest';
import { extractWaveformPeaks } from '../../src/audio/bpmEstimator';
import { waveformRatioFromX } from '../../src/local-studio/components/WaveformView';

/** Amostras de 16 bits intercaladas: ruído com um volume que muda a cada 997 quadros. */
function signal(frames: number, channels: number, start: number): Float32Array[] {
  let seed = start;
  const random = () => (seed = (Math.imul(seed, 1103515245) + 12345) & 0x7fffffff);
  const out = Array.from({ length: channels }, () => new Float32Array(frames));
  let level = 0;
  for (let f = 0; f < frames; f++) {
    if (f % 997 === 0) level = (random() >> 8) % 32768;
    for (const data of out) data[f] = (((random() >> 8) % (2 * level + 1)) - level) / 32768;
  }
  return out;
}

it('gera as ondas e os toques para o app nativo', async () => {
  const sizes: [number, number][] = [
    [1, 1], [50, 2], [119, 1], [120, 2], [121, 1], [5000, 2], [61440, 1], [61441, 2], [100_003, 2], [122_880, 1],
    [700_001, 2], [1_323_000, 1],
  ];
  const waves = sizes.map(([frames, channels], i) => {
    const data = signal(frames, channels, 1000 + i);
    const peaks = extractWaveformPeaks({
      length: frames, numberOfChannels: channels, sampleRate: 48000,
      getChannelData: (c: number) => data[c]!,
    });
    expect(peaks).toHaveLength(120);
    return { frames, channels, seed: 1000 + i, peaks: peaks.map((p) => Math.round(p * 1000)) };
  });
  const touches = [0, 10, 24, 25, 200, 312, 324, 720].flatMap((width) =>
    [-5, 0, 11, 12, 19.5, 20, 20.5, 33, 100, 161.25, 299, 312, 400, 900].map((x) => [x, width, waveformRatioFromX(x, 0, width)]),
  );
  const json = `{"waves":[\n${waves.map((w) => JSON.stringify(w)).join(',\n')}\n],\n"touches":${JSON.stringify(touches)}}\n`;
  await expect(json).toMatchFileSnapshot('../../../../packages/audio-reference/reference/waveform.json');
});
