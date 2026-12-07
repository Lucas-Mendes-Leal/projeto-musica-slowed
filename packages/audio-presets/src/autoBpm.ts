import {
  DEFAULT_AUDIO_SETTINGS,
  getPresetById,
  isPresetId,
  isReverbRoomType,
} from './presets.js';
import {
  AUDIO_LIMITS,
  type AudioSettings,
  type AutoBpmRecommendation,
  type PresetId,
  type ReverbRoomType,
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

const ROOM_LABELS_PT: Record<ReverbRoomType, string> = {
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
  };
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

function describeStaticPreset(presetId: PresetId): string {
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
    default:
      return 'Modo personalizado usa os ajustes manuais escolhidos por você.';
  }
}

export function computeAutoSettings(
  presetId: PresetId,
  detectedBpm: number | null,
): AutoBpmRecommendation {
  const preset = getPresetById(presetId);
  const validBpm = normalizeDetectedBpm(detectedBpm);
  const baseSettings = clampAudioSettings(preset.settings);

  if (!preset.autoBpm) {
    const speed = baseSettings.speed;
    const targetBpm = validBpm !== null ? Math.round(validBpm * speed) : 0;

    return {
      detectedBpm: validBpm,
      targetBpm,
      recommendedSpeed: speed,
      clamped: false,
      explanation: describeStaticPreset(preset.id),
      settings: baseSettings,
    };
  }

  const auto = preset.autoBpm;

  if (validBpm === null) {
    return {
      detectedBpm: null,
      targetBpm: auto.idealBpm,
      recommendedSpeed: baseSettings.speed,
      clamped: false,
      explanation: `Não foi possível detectar o ritmo (BPM) com segurança; aplicamos o padrão equilibrado de ${preset.label} (${baseSettings.speed.toFixed(2)}x).`,
      settings: baseSettings,
    };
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

  return {
    detectedBpm: validBpm,
    targetBpm,
    recommendedSpeed: settings.speed,
    clamped,
    explanation,
    settings,
  };
}
