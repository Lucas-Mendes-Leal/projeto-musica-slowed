import {
  DEFAULT_AUDIO_SETTINGS,
  canCombineAmbiences,
  getPresetById,
  isAmbiencePresetId,
  isPresetId,
  isReverbRoomType,
  isSpeedPresetId,
  orderAmbiences,
} from './presets.js';
import {
  AUDIO_LIMITS,
  TEXTURE_FIELDS,
  type AmbiencePresetId,
  type AudioSettings,
  type AutoBpmRecommendation,
  type PresetId,
  type ReverbRoomType,
  type SpectralProfile,
} from './types.js';

function roundTo(value: number, decimals: number): number {
  const factor = 10 ** decimals;
  const rounded = Math.round(value * factor) / factor;
  return Object.is(rounded, -0) ? 0 : rounded;
}

function clampNumeric(
  raw: unknown,
  limits: { readonly min: number; readonly max: number; readonly default: number },
  decimals: number,
): number {
  const numeric = typeof raw === 'number' && Number.isFinite(raw) ? raw : limits.default;
  const clamped = Math.min(limits.max, Math.max(limits.min, numeric));
  return roundTo(clamped, decimals);
}

export const ROOM_LABELS_PT: Record<ReverbRoomType, string> = {
  none: 'sem eco',
  room: 'Quarto',
  hall: 'Salão',
  cathedral: 'Catedral',
  dream: 'Etéreo',
};

export function clampAudioSettings(input: Partial<AudioSettings>): AudioSettings {
  const base = DEFAULT_AUDIO_SETTINGS;
  const presetId: PresetId =
    typeof input.presetId === 'string' && isPresetId(input.presetId)
      ? input.presetId
      : base.presetId;

  const reverbRoom: ReverbRoomType =
    typeof input.reverbRoom === 'string' && isReverbRoomType(input.reverbRoom)
      ? input.reverbRoom
      : base.reverbRoom;

  const reverbWet =
    reverbRoom === 'none' ? 0 : clampNumeric(input.reverbWet, AUDIO_LIMITS.reverbWet, 2);

  // Fase 6: o ambiente misturado só vale junto de um preset de velocidade.
  // Fase 7: o segundo ambiente só vale junto do primeiro, de outro grupo e em par liberado,
  // e os dois ficam sempre na ordem fixa dos grupos.
  // Etapa 7.7: também num personalizado (de Slowed/Nightcore; quem decide é a tela, que sabe
  // de qual personalizado salvo a mistura veio).
  let ambienceId =
    (isSpeedPresetId(presetId) || presetId === 'custom') && isAmbiencePresetId(input.ambienceId)
      ? input.ambienceId
      : null;
  let secondAmbienceId: AmbiencePresetId | null = null;
  if (
    ambienceId !== null &&
    isAmbiencePresetId(input.secondAmbienceId) &&
    canCombineAmbiences(ambienceId, input.secondAmbienceId).ok
  ) {
    [ambienceId, secondAmbienceId] = orderAmbiences(ambienceId, input.secondAmbienceId);
  }

  return {
    presetId,
    enabled: typeof input.enabled === 'boolean' ? input.enabled : base.enabled,
    speed: clampNumeric(input.speed, AUDIO_LIMITS.speed, 2),
    preservePitch:
      typeof input.preservePitch === 'boolean' ? input.preservePitch : base.preservePitch,
    pitchSemitones: clampNumeric(input.pitchSemitones, AUDIO_LIMITS.pitchSemitones, 1),
    reverbRoom,
    reverbWet,
    bassBoostDb: clampNumeric(input.bassBoostDb, AUDIO_LIMITS.bassBoostDb, 1),
    midGainDb: clampNumeric(input.midGainDb, AUDIO_LIMITS.midGainDb, 1),
    trebleGainDb: clampNumeric(input.trebleGainDb, AUDIO_LIMITS.trebleGainDb, 1),
    highPassHz: clampNumeric(input.highPassHz, AUDIO_LIMITS.highPassHz, 0),
    lowPassHz: clampNumeric(input.lowPassHz, AUDIO_LIMITS.lowPassHz, 0),
    saturation: clampNumeric(input.saturation, AUDIO_LIMITS.saturation, 2),
    pan8dEnabled:
      typeof input.pan8dEnabled === 'boolean' ? input.pan8dEnabled : base.pan8dEnabled,
    pan8dRateHz: clampNumeric(input.pan8dRateHz, AUDIO_LIMITS.pan8dRateHz, 2),
    ...(ambienceId !== null ? { ambienceId } : {}),
    ...(secondAmbienceId !== null ? { secondAmbienceId } : {}),
    ...clampTextureFields(input),
  };
}

/** Etapa 6.4: campos de textura só aparecem quando valem mais que 0. */
function clampTextureFields(input: Partial<AudioSettings>): Partial<AudioSettings> {
  const out: Partial<AudioSettings> = {};
  for (const field of TEXTURE_FIELDS) {
    const value = clampNumeric(input[field], AUDIO_LIMITS[field], 2);
    if (value > 0) {
      out[field] = value;
    }
  }
  return out;
}

function normalizeDetectedBpm(detectedBpm: number | null): number | null {
  if (
    detectedBpm === null ||
    typeof detectedBpm !== 'number' ||
    !Number.isFinite(detectedBpm) ||
    detectedBpm < AUDIO_LIMITS.bpm.min ||
    detectedBpm > AUDIO_LIMITS.bpm.max
  ) {
    return null;
  }
  return Math.round(detectedBpm);
}

/** O texto do modo Automático nos presets que não dependem do ritmo. */
export function describeStaticPreset(presetId: PresetId): string {
  switch (presetId) {
    case 'normal':
      return 'Modo Normal mantém a música exatamente como no original, sem alterar velocidade ou eco.';
    case '8d-audio':
      return 'O efeito 8D mantém a velocidade original da faixa e aplica movimento espacial com eco Etéreo.';
    case 'muffled':
      return 'Quarto ao Lado aplica abafamento de parede (~950 Hz) com eco curto de Quarto.';
    case 'underwater':
      return "Debaixo d'Água aplica filtro profundo (~520 Hz) e eco Etéreo longo, preservando o clima submerso.";
    case 'vintage-radio':
      return 'Rádio Antigo filtra graves e agudos (380 Hz–3 kHz) com textura quente de rádio AM.';
    case 'bass-boost':
      return 'Bass Boosted mantém a velocidade original e reforça os graves (+7.0 dB) com limiter anti-estouro.';
    case 'empty-mall':
      return 'Shopping Vazio mantém a velocidade original com eco gigante de Catedral e agudos suaves (~7 kHz).';
    case 'concert-hall':
      return 'Show ao Vivo mantém a velocidade original com eco de Salão grande, como numa arena.';
    case 'phonk-drive':
      return 'Phonk mantém a velocidade original com graves fortes (+6.5 dB) e saturação pesada, com limiter anti-estouro.';
    case 'cassette':
      return 'Fita Cassete mantém a velocidade original e imita uma fita K7: oscilação leve, chiado de fita e agudos gastos.';
    case 'rain':
      return 'Chuva mantém a velocidade original e junta uma chuva calma de verdade ao fundo, com eco leve de quarto.';
    case 'storm':
      return 'Tempestade mantém a velocidade original e junta chuva forte com trovões ao fundo.';
    default:
      return 'Modo personalizado usa os ajustes manuais escolhidos por você.';
  }
}

export function adaptAutoRecommendationToSpectral(
  recommendation: AutoBpmRecommendation,
  spectral: SpectralProfile,
): AutoBpmRecommendation {
  const base = recommendation.settings;
  if (!base.enabled) {
    return recommendation;
  }

  let { bassBoostDb, midGainDb, trebleGainDb, highPassHz, lowPassHz, reverbWet } = base;
  const notes: string[] = [];

  if (spectral.subBassPct > 45 && (base.speed <= 0.96 || base.bassBoostDb > 0)) {
    const subExcess = Math.min(1, (spectral.subBassPct - 45) / 30);
    if (base.presetId === 'bass-boost') {
      bassBoostDb = roundTo(Math.max(1.5, bassBoostDb * (1 - 0.55 * subExcess)), 1);
    } else {
      const extraTrim = spectral.subBassPct >= 58 ? 1 * subExcess : 0;
      if (bassBoostDb > 0) {
        bassBoostDb = roundTo(bassBoostDb * (1 - 0.85 * subExcess) - extraTrim, 1);
      } else if (base.speed < 0.95) {
        bassBoostDb = roundTo(bassBoostDb - 1.2 * subExcess, 1);
      }
    }
    highPassHz = Math.max(highPassHz, Math.round(24 + 14 * subExcess));
    if (base.reverbRoom !== 'none' && reverbWet > 0.1) {
      reverbWet = Math.max(0.08, roundTo(reverbWet - 0.04 * subExcess, 2));
    }
    notes.push(' Subgrave intenso contido para evitar saturação.');
  }

  if (spectral.muddinessPct > 22) {
    const mudExcess = Math.min(1, (spectral.muddinessPct - 22) / 14);
    if (base.reverbRoom !== 'none' && reverbWet > 0.08) {
      reverbWet = Math.max(0.08, roundTo(reverbWet - (0.04 + 0.06 * mudExcess), 2));
    }
    midGainDb = roundTo(midGainDb - (0.8 + 0.8 * mudExcess), 1);
    if (bassBoostDb > 0.5) {
      bassBoostDb = roundTo(bassBoostDb - 0.8 * mudExcess, 1);
    }
    notes.push(' Eco e médios-graves suavizados para manter clareza.');
  } else if (base.speed <= 0.86 && spectral.muddinessPct > 13 && base.reverbRoom !== 'none') {
    midGainDb = roundTo(midGainDb - 0.5, 1);
    reverbWet = Math.min(reverbWet, 0.3);
  }

  if (base.speed >= 1.12 && (spectral.brightnessHz > 2400 || spectral.sibilancePct >= 0.65)) {
    const brightRatio = Math.max(0, (spectral.brightnessHz - 2400) / 1600);
    const sibRatio = Math.max(0, (spectral.sibilancePct - 0.6) / 2.4);
    const sibFactor = Math.min(1, Math.max(0.25, Math.max(brightRatio, sibRatio)));
    const safeLpf = Math.round(15500 - 2500 * sibFactor);
    lowPassHz = Math.min(lowPassHz, Math.max(11500, safeLpf));
    if (trebleGainDb > 0) {
      trebleGainDb = roundTo(Math.max(-1, trebleGainDb - 2 * sibFactor), 1);
    }
    notes.push(' Filtro suave ativo para conter sibilância.');
  }

  const adaptedSettings = clampAudioSettings({
    ...base,
    bassBoostDb,
    midGainDb,
    trebleGainDb,
    highPassHz,
    lowPassHz,
    reverbWet,
  });

  if (
    notes.length === 0 &&
    adaptedSettings.bassBoostDb === base.bassBoostDb &&
    adaptedSettings.midGainDb === base.midGainDb &&
    adaptedSettings.trebleGainDb === base.trebleGainDb &&
    adaptedSettings.highPassHz === base.highPassHz &&
    adaptedSettings.lowPassHz === base.lowPassHz &&
    adaptedSettings.reverbWet === base.reverbWet
  ) {
    return recommendation;
  }

  return {
    ...recommendation,
    explanation: `${recommendation.explanation}${notes.join('')}`,
    settings: adaptedSettings,
  };
}

export function computeAutoSettings(
  presetId: PresetId,
  detectedBpm: number | null,
  spectral?: SpectralProfile | null,
): AutoBpmRecommendation {
  const preset = getPresetById(presetId);
  const validBpm = normalizeDetectedBpm(detectedBpm);
  const baseSettings = clampAudioSettings(preset.settings);
  const finish = (rec: AutoBpmRecommendation): AutoBpmRecommendation =>
    spectral ? adaptAutoRecommendationToSpectral(rec, spectral) : rec;

  if (!preset.autoBpm) {
    const speed = baseSettings.speed;
    const targetBpm = validBpm !== null ? Math.round(validBpm * speed) : 0;

    return finish({
      detectedBpm: validBpm,
      targetBpm,
      recommendedSpeed: speed,
      clamped: false,
      explanation: describeStaticPreset(preset.id),
      settings: baseSettings,
    });
  }

  const auto = preset.autoBpm;

  if (validBpm === null) {
    return finish({
      detectedBpm: null,
      targetBpm: auto.idealBpm,
      recommendedSpeed: baseSettings.speed,
      clamped: false,
      explanation: `Não foi possível detectar o ritmo (BPM) com segurança; aplicamos o padrão equilibrado de ${preset.label} (${baseSettings.speed.toFixed(2)}x).`,
      settings: baseSettings,
    });
  }

  const span = auto.referenceFastBpm - auto.referenceSlowBpm;
  const rawT = span > 0 ? (validBpm - auto.referenceSlowBpm) / span : 0.5;
  const clamped = rawT <= 0 || rawT >= 1;
  const tClamped = Math.min(1, Math.max(0, rawT));

  const recommendedSpeed = roundTo(
    auto.maxSpeed - tClamped * (auto.maxSpeed - auto.minSpeed),
    2,
  );
  const targetBpm = Math.round(validBpm * recommendedSpeed);

  let reverbWet = baseSettings.reverbWet;
  let lowPassHz = baseSettings.lowPassHz;
  let extraNote = '';

  if (auto.direction === 'slow') {
    if (baseSettings.reverbRoom === 'none') {
      extraNote = ' Timbre limpo e grave sem eco.';
    } else if (validBpm <= auto.referenceSlowBpm) {
      reverbWet = Math.max(0.1, roundTo(baseSettings.reverbWet - 0.04, 2));
      extraNote = ` Eco ${ROOM_LABELS_PT[baseSettings.reverbRoom]} moderado (${Math.round(reverbWet * 100)}%) para não embolar a batida.`;
    } else {
      extraNote = ` Eco ${ROOM_LABELS_PT[baseSettings.reverbRoom]} (${Math.round(reverbWet * 100)}%) com proteção contra estouro ligada.`;
    }
  } else if (recommendedSpeed > 1.15) {
    const progress = Math.min(1, Math.max(0, (recommendedSpeed - 1.15) / (1.35 - 1.15)));
    const progressiveCutoff = Math.round(17000 - progress * 2000);
    lowPassHz = Math.min(baseSettings.lowPassHz, progressiveCutoff);
    extraNote = ` Filtro anti-chiado ajustado em ${(lowPassHz / 1000).toFixed(1)} kHz para evitar agudos estridentes.`;
  }

  const settings = clampAudioSettings({
    ...baseSettings,
    speed: recommendedSpeed,
    reverbWet,
    lowPassHz,
  });

  const paceDesc =
    validBpm <= auto.referenceSlowBpm
      ? 'Música já lenta'
      : validBpm >= auto.referenceFastBpm
        ? 'Música agitada'
        : 'Ritmo médio';

  const explanation = `${paceDesc} (${validBpm} BPM): ${preset.label} calibrado para ${settings.speed.toFixed(2)}x (~${targetBpm} BPM).${extraNote}`;

  return finish({
    detectedBpm: validBpm,
    targetBpm,
    recommendedSpeed: settings.speed,
    clamped,
    explanation,
    settings,
  });
}
