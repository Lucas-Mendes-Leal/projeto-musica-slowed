import {
  AMBIENCE_PRESET_IDS,
  customBaseSettings,
  mixAmbienceIntoCustomSettings,
  clampAudioSettings,
  resolveCustomPresetFamily,
  type AmbiencePresetId,
  type AudioSettings,
} from '../src/index.js';
import { buildClampCases } from './clampCases.js';

/**
 * Fase 18 (N5.3c): a mistura de 1 ou 2 ambientes sobre personalizados salvos e a categoria deles, para o app nativo
 * conferir (`CustomPresetParityTest`). As bases são as dos casos de limite, já dentro dos limites.
 */
export function buildCustomMixCases() {
  const bases = buildClampCases()
    .map((c) => c.output)
    .slice(0, 60);
  const ids = AMBIENCE_PRESET_IDS;
  return bases.map((base: AudioSettings, i) => {
    const mixes: { ambiences: AmbiencePresetId[]; output: AudioSettings }[] = [
      { ambiences: [], output: customBaseSettings(base) },
    ];
    for (let j = 0; j < 4; j += 1) {
      const first = ids[(i + j * 3) % ids.length]!;
      const second = j < 2 ? null : ids[(i * 5 + j) % ids.length]!;
      mixes.push({
        ambiences: second === null ? [first] : [first, second],
        output: clampAudioSettings(mixAmbienceIntoCustomSettings(base, first, second)),
      });
    }
    return { base, family: resolveCustomPresetFamily({ settings: base }), mixes };
  });
}
